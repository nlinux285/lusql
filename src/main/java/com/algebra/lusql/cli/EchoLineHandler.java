package com.algebra.lusql.cli;

/**
 * The placeholder handler used before the SQL engine exists.
 *
 * <ul>
 *   <li>{@code .exit} (spaces around it allowed): stop.
 *   <li>A blank or space-only line: skip it.
 *   <li>Anything else: print {@code echo: <line>}, keeping the line exactly as typed.
 * </ul>
 */
public final class EchoLineHandler implements LineHandler {

    private static final String EXIT_COMMAND = ".exit";
    private static final String ECHO_PREFIX = "echo: ";

    @Override
    public LineResult handle(String line) {
        String trimmed = line.strip();
        if (trimmed.equals(EXIT_COMMAND)) {
            return LineResult.exit();
        }
        if (trimmed.isEmpty()) {
            return LineResult.skip();
        }
        return LineResult.print(ECHO_PREFIX + line);
    }
}
