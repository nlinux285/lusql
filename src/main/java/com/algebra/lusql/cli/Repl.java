package com.algebra.lusql.cli;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;

/**
 * The interactive shell (REPL = read, evaluate, print, loop).
 *
 * <p>It prints a banner, then reads lines until {@code .exit} or the end of the input.
 * For now every line is only echoed back as {@code echo: <line>}. The SQL engine is plugged in
 * in a later Phase. It always writes {@code "\n"} (not the system line separator), so its output
 * is identical on every platform.
 */
public final class Repl {

    private static final String BANNER = "lusql - a small SQL database\nType .exit to quit.\n";
    private static final String PROMPT = "lusql> ";
    private static final String EXIT_COMMAND = ".exit";
    private static final String ECHO_PREFIX = "echo: ";

    private final BufferedReader in;
    private final Writer out;

    public Repl(Reader in, Writer out) {
        this.in = (in instanceof BufferedReader buffered) ? buffered : new BufferedReader(in);
        this.out = out;
    }

    /** Runs the shell until {@code .exit} or the end of the input. */
    public void run() throws IOException {
        out.write(BANNER);
        while (true) {
            out.write(PROMPT);
            out.flush();
            String line = in.readLine();
            if (line == null) {
                out.write("\n"); // end of input: leave the cursor on a fresh line
                break;
            }
            String trimmed = line.strip();
            if (trimmed.equals(EXIT_COMMAND)) {
                break;
            }
            if (trimmed.isEmpty()) {
                continue;
            }
            out.write(ECHO_PREFIX + line + "\n");
        }
        out.flush();
    }
}
