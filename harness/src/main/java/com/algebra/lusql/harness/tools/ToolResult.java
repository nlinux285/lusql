package com.algebra.lusql.harness.tools;

import java.util.Objects;

/**
 * Structured result of a tool call: ok flag, error class (NONE when ok) and output text.
 */
public final class ToolResult {

    /** Error classes of a tool call. NONE only when the call succeeded. */
    public enum ErrorClass {
        NONE,
        UNKNOWN_TOOL,
        INVALID_ARGS,
        DENIED,
        FAILED
    }

    private final boolean ok;
    private final ErrorClass error;
    private final String output;

    private ToolResult(boolean ok, ErrorClass error, String output) {
        this.ok = ok;
        this.error = error;
        this.output = output == null ? "" : output;
    }

    public static ToolResult ok(String output) {
        return new ToolResult(true, ErrorClass.NONE, output);
    }

    public static ToolResult error(ErrorClass error, String message) {
        Objects.requireNonNull(error, "error");
        if (error == ErrorClass.NONE) {
            throw new IllegalArgumentException("an error result needs an error class other than NONE");
        }
        return new ToolResult(false, error, message);
    }

    public static ToolResult unknownTool(String message) {
        return error(ErrorClass.UNKNOWN_TOOL, message);
    }

    public static ToolResult invalidArgs(String message) {
        return error(ErrorClass.INVALID_ARGS, message);
    }

    public static ToolResult denied(String message) {
        return error(ErrorClass.DENIED, message);
    }

    public static ToolResult failed(String message) {
        return error(ErrorClass.FAILED, message);
    }

    public boolean isOk() {
        return ok;
    }

    public ErrorClass error() {
        return error;
    }

    public String output() {
        return output;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ToolResult other)) {
            return false;
        }
        return ok == other.ok && error == other.error && output.equals(other.output);
    }

    @Override
    public int hashCode() {
        return Objects.hash(ok, error, output);
    }

    @Override
    public String toString() {
        return "ToolResult{ok=" + ok + ", error=" + error + ", output='" + output + "'}";
    }
}
