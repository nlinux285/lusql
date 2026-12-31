package com.algebra.lusql.harness.mcp;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Line loop for an {@link McpServer}: reads UTF-8 lines, skips blank lines, hands each line
 * to {@link McpServer#handle} and writes each non-null answer followed by a newline, flushing
 * after each answer. Stops at the end of the input.
 */
public final class McpStdioLoop {

    private final McpServer server;

    public McpStdioLoop(McpServer server) {
        this.server = Objects.requireNonNull(server, "server");
    }

    /** Runs until the end of the input. */
    public void run(InputStream in, OutputStream out) {
        Objects.requireNonNull(in, "in");
        Objects.requireNonNull(out, "out");
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        Writer writer = new BufferedWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8));
        try {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) {
                    continue;
                }
                String answer = server.handle(line);
                if (answer != null) {
                    writer.write(answer);
                    writer.write('\n');
                    writer.flush();
                }
            }
            writer.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
