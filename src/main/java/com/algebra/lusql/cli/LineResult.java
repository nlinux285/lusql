package com.algebra.lusql.cli;

/**
 * What to do after one input line has been handled: print some text, skip the line, or stop.
 *
 * @param action what the caller (shell or script runner) must do
 * @param text   the text to print, without a line ending; empty unless the action is PRINT
 */
public record LineResult(Action action, String text) {

    /** The three things a caller can be told to do. */
    public enum Action { PRINT, SKIP, EXIT }

    private static final LineResult SKIP = new LineResult(Action.SKIP, "");
    private static final LineResult EXIT = new LineResult(Action.EXIT, "");

    public static LineResult print(String text) {
        return new LineResult(Action.PRINT, text);
    }

    public static LineResult skip() {
        return SKIP;
    }

    public static LineResult exit() {
        return EXIT;
    }
}
