package com.algebra.lusql.cli;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintStream;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

/**
 * Program entry point.
 *
 * <ul>
 *   <li>No argument: the interactive shell.
 *   <li>One argument: script mode, the argument is the file to run.
 *   <li>More arguments: an error.
 * </ul>
 *
 * Program-level errors go to the error stream and end with exit code 1.
 */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) throws IOException {
        int exitCode = run(args, System.in, System.out, System.err);
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    /** The whole program with its streams passed in, so tests can run it. Returns the exit code. */
    static int run(String[] args, InputStream stdin, PrintStream stdout, PrintStream stderr) throws IOException {
        Writer out = new OutputStreamWriter(stdout, StandardCharsets.UTF_8);
        if (args.length == 0) {
            Reader in = new InputStreamReader(stdin, StandardCharsets.UTF_8);
            new Repl(in, out).run();
            return 0;
        }
        if (args.length > 1) {
            return fail(stderr, "error: expected at most one file argument");
        }
        try (Reader in = Files.newBufferedReader(Path.of(args[0]), StandardCharsets.UTF_8)) {
            new ScriptRunner().run(in, out);
            return 0;
        } catch (IOException | InvalidPathException e) {
            out.flush(); // keep any output already produced in front of the error message
            return fail(stderr, "error: cannot read file '" + args[0] + "'");
        }
    }

    private static int fail(PrintStream stderr, String message) {
        stderr.print(message + "\n");
        stderr.flush();
        return 1;
    }
}
