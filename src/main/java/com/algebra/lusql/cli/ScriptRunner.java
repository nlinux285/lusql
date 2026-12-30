package com.algebra.lusql.cli;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;

/**
 * Script mode: reads lines from a text source (normally a file) and gives each one to the same
 * {@link LineHandler} the shell uses. Unlike the shell it prints no banner and no prompt, so the
 * output holds only results and can be compared with a saved file (a "golden" test).
 *
 * <p>A UTF-8 byte-order mark at the start of the file (which Windows editors and PowerShell often
 * add) is ignored, so it never ends up inside the first line.
 */
public final class ScriptRunner {

    private static final char BYTE_ORDER_MARK = '\uFEFF';

    private final LineHandler handler;

    public ScriptRunner() {
        this(new EchoLineHandler());
    }

    public ScriptRunner(LineHandler handler) {
        this.handler = handler;
    }

    /** Runs every line until the handler says stop or the input ends. */
    public void run(Reader in, Writer out) throws IOException {
        BufferedReader reader = (in instanceof BufferedReader buffered) ? buffered : new BufferedReader(in);
        boolean first = true;
        boolean running = true;
        while (running) {
            String line = reader.readLine();
            if (line == null) {
                break;
            }
            if (first) {
                first = false;
                if (!line.isEmpty() && line.charAt(0) == BYTE_ORDER_MARK) {
                    line = line.substring(1);
                }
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
