package com.algebra.lusql.harness.tools;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Runs an external process. The standard tools only start processes through this interface,
 * so tests can replace it with a fake and start no real process.
 */
public interface ProcessRunner {

    /** Outcome of a finished process. */
    record Outcome(int exitCode, String output, boolean timedOut) {
        public Outcome {
            output = output == null ? "" : output;
        }
    }

    /**
     * Runs the command (program and arguments, no shell) in the working directory and waits for it.
     *
     * @param command          program followed by its arguments; never interpreted by a shell
     * @param workingDirectory directory to run in
     * @param timeoutSeconds   maximum run time; the process is killed when it is exceeded
     */
    Outcome run(List<String> command, Path workingDirectory, long timeoutSeconds) throws Exception;

    /** Real implementation based on {@link ProcessBuilder}. */
    static ProcessRunner system() {
        return (command, workingDirectory, timeoutSeconds) -> {
            Objects.requireNonNull(command, "command");
            if (command.isEmpty()) {
                throw new IllegalArgumentException("empty command");
            }
            ProcessBuilder pb = new ProcessBuilder(List.copyOf(command));
            pb.directory(workingDirectory.toFile());
            pb.redirectErrorStream(true);
            Process process = pb.start();
            StringBuilder out = new StringBuilder();
            Thread reader = new Thread(() -> {
                try (var in = process.getInputStream()) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        synchronized (out) {
                            out.append(new String(buf, 0, n, java.nio.charset.StandardCharsets.UTF_8));
                        }
                    }
                } catch (java.io.IOException ignored) {
                    // process ended or was killed
                }
            });
            reader.setDaemon(true);
            reader.start();
            boolean finished = process.waitFor(timeoutSeconds, java.util.concurrent.TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                process.waitFor(5, java.util.concurrent.TimeUnit.SECONDS);
            }
            reader.join(2000);
            String text;
            synchronized (out) {
                text = out.toString();
            }
            return new Outcome(finished ? process.exitValue() : -1, text, !finished);
        };
    }
}
