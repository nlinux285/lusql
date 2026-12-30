package com.algebra.lusql.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * Stage P0.S3 golden test: run src/test/sql/echo.sql and demand that the output equals the saved
 * answer src/test/sql/echo.out exactly. The answer was written by hand from the plan, not copied
 * from the program's output.
 */
class GoldenEchoTest {

    private static final Path SCRIPT = Path.of("src/test/sql/echo.sql");
    private static final Path EXPECTED = Path.of("src/test/sql/echo.out");

    @Test
    void echoScriptOutputEqualsTheSavedAnswer() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int code = Main.run(new String[] {SCRIPT.toString()}, new ByteArrayInputStream(new byte[0]),
                new PrintStream(out, true, StandardCharsets.UTF_8), new PrintStream(err, true, StandardCharsets.UTF_8));

        assertEquals(0, code);
        assertEquals("", err.toString(StandardCharsets.UTF_8));
        assertEquals(Files.readString(EXPECTED, StandardCharsets.UTF_8), out.toString(StandardCharsets.UTF_8));
    }
}
