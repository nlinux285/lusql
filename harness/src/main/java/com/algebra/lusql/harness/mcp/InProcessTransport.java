package com.algebra.lusql.harness.mcp;

import java.util.Objects;

/**
 * In-memory transport: hands each JSON-RPC line straight to {@link McpServer#handle} in the same program.
 * No process and no network. Returns null for notifications (the server sends no answer).
 */
public final class InProcessTransport implements McpTransport {

    private final McpServer server;

    public InProcessTransport(McpServer server) {
        this.server = Objects.requireNonNull(server, "server");
    }

    @Override
    public String exchange(String requestLine) throws Exception {
        return server.handle(requestLine);
    }
}
