package com.algebra.lusql.cli;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;

/**
 * The interactive shell (REPL = read, evaluate, print, loop).
 *
 * <p>It prints a banner, then reads lines and gives each one to the {@link LineHandler} until the
 * handler says stop or the input ends. It holds no logic about what a line means. It always
 * writes {@code "\n"} (not the system line separator), so its output is identical on every
 * platform.
 */
public final class Repl {

    private static final String BANNER = "lusql - a small SQL database\nType .exit to quit.\n";
    private static final String PROMPT = "lusql> ";

    private final BufferedReader in;
    private final Writer out;
    private final LineHandler handler;

    public Repl(Reader in, Writer out) {
        this(in, out, new EchoLineHandler());
    }

    public Repl(Reader in, Writer out, LineHandler handler) {
        this.in = (in instanceof BufferedReader buffered) ? buffered : new BufferedReader(in);
        this.out = out;
        this.handler = handler;
    }

    /** Runs the shell until the handler says stop or the end of the input. */
    public void run() throws IOException {
        out.write(BANNER);
        boolean running = true;
        while (running) {
            out.write(PROMPT);
            out.flush();
            String line = in.readLine();
            if (line == null) {
                out.write("\n"); // end of input: leave the cursor on a fresh line
                break;
            }
            LineResult result = handler.handle(line);
            switch (result.action()) {
                case PRINT -> out.write(result.text() + "\n");
                case SKIP -> { }
                case EXIT -> running = false;
            }
        }
        out.flush();
    }
}
