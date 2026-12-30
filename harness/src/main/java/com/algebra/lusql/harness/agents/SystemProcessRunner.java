package com.algebra.lusql.harness.agents;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * The real {@link ProcessRunner}. Output is read on separate threads (so a chatty program cannot
 * block), capped at 1 MiB per stream, and a program that runs too long is killed together with the
 * programs it started.
 */
public final class SystemProcessRunner implements ProcessRunner {

    static final int MAX_CAPTURE_BYTES = 1_048_576;

    @Override
    public ProcessResult run(List<String> command, Path workDir, String stdin, Duration timeout)
            throws IOException {
        ProcessBuilder builder = new ProcessBuilder(command);
        if (workDir != null) {
            builder.directory(workDir.toFile());
        }
        Process process = builder.start();
        CompletableFuture<String> out = capture(process.getInputStream());
        CompletableFuture<String> err = capture(process.getErrorStream());
        byte[] input = stdin == null ? new byte[0] : stdin.getBytes(StandardCharsets.UTF_8);
        Thread writer = new Thread(() -> {
            try (OutputStream stream = process.getOutputStream()) {
                stream.write(input);
            } catch (IOException ignored) {
                // The program may exit without reading all of its input. Its exit code tells the story.
            }
        });
        writer.setDaemon(true);
        writer.start();

        boolean finished;
        try {
            finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            kill(process);
            Thread.currentThread().interrupt();
            throw new IOException("interrupted while waiting for " + command.get(0));
        }
        if (!finished) {
            kill(process);
            try {
                process.waitFor(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        return new ProcessResult(finished ? process.exitValue() : -1, join(out), join(err), !finished);
    }

    private static void kill(Process process) {
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
    }

    private static CompletableFuture<String> capture(InputStream stream) {
        CompletableFuture<String> result = new CompletableFuture<>();
        Thread reader = new Thread(() -> {
            try (stream) {
                byte[] buffer = new byte[8192];
                int total = 0;
                ByteArrayOutputStream collected = new ByteArrayOutputStream();
                int n;
                while ((n = stream.read(buffer)) >= 0) {
                    int room = MAX_CAPTURE_BYTES - total;
                    if (room > 0) {
                        int take = Math.min(room, n);
                        collected.write(buffer, 0, take);
                        total += take;
                    }
                }
                result.complete(new String(collected.toByteArray(), StandardCharsets.UTF_8));
            } catch (IOException e) {
                result.complete("");
            }
        });
        reader.setDaemon(true);
        reader.start();
        return result;
    }

    private static String join(CompletableFuture<String> future) {
        try {
            return future.get(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            future.cancel(true);
            return "";
        }
    }
}
