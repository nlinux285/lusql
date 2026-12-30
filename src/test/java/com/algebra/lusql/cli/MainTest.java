package com.algebra.lusql.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** Stage P0.S2: Main wires the real standard input and output to the shell. */
class MainTest {

    @Test
    void mainRunsTheShellOnStandardInputAndOutput() throws IOException {
        InputStream originalIn = System.in;
        PrintStream originalOut = System.out;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        try {
            System.setIn(new ByteArrayInputStream("caf\u00e9\n.exit\n".getBytes(StandardCharsets.UTF_8)));
            System.setOut(new PrintStream(captured, true, StandardCharsets.UTF_8));
            Main.main(new String[0]);
        } finally {
            System.setIn(originalIn);
            System.setOut(originalOut);
        }
        assertEquals(
                "lusql - a small SQL database\nType .exit to quit.\nlusql> echo: caf\u00e9\nlusql> ",
                captured.toString(StandardCharsets.UTF_8));
    }
}
