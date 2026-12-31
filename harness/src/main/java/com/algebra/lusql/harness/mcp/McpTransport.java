package com.algebra.lusql.harness.mcp;

/**
 * Minimal transport used by {@link McpClient}: sends one JSON-RPC line and returns the one answer line.
 * For a notification the answer may be null.
 */
public interface McpTransport {

    /**
     * Sends one JSON-RPC request line and returns the answer line (null for a notification).
     *
     * @param requestLine one line of JSON
     * @return the answer line, or null when the server sends no answer
     * @throws Exception on any transport problem
     */
    String exchange(String requestLine) throws Exception;
}
