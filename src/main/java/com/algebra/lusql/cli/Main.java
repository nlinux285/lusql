package com.algebra.lusql.cli;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;

/**
 * Program entry point. At this stage it only starts the interactive shell.
 * Script mode (a file argument) is added in Stage P0.S3.
 */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) throws IOException {
        Reader in = new InputStreamReader(System.in, StandardCharsets.UTF_8);
        Writer out = new OutputStreamWriter(System.out, StandardCharsets.UTF_8);
        new Repl(in, out).run();
    }
}
