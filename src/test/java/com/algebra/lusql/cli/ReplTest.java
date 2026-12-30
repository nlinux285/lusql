package com.algebra.lusql.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import org.junit.jupiter.api.Test;

/** Stage P0.S2: the shell prints a banner, echoes lines as "echo: <line>" and stops at ".exit". */
class ReplTest {

    // Literal text on purpose: the tests must not reuse the constants of the class under test.
    private static final String BANNER = "lusql - a small SQL database\nType .exit to quit.\n";
    private static final String PROMPT = "lusql> ";

    private static String run(String input) throws IOException {
        StringWriter out = new StringWriter();
        new Repl(new StringReader(input), out).run();
        return out.toString();
    }

    @Test
    void printsBannerAndEchoesOneLine() throws IOException {
        assertEquals(BANNER + PROMPT + "echo: hello\n" + PROMPT, run("hello\n.exit\n"));
    }

    @Test
    void echoesSeveralLinesInOrder() throws IOException {
        assertEquals(
                BANNER + PROMPT + "echo: one\n" + PROMPT + "echo: two\n" + PROMPT + "echo: three\n" + PROMPT,
                run("one\ntwo\nthree\n.exit\n"));
    }

    @Test
    void exitStopsAtOnce() throws IOException {
        assertEquals(BANNER + PROMPT, run(".exit\n"));
    }

    @Test
    void linesAfterExitAreIgnored() throws IOException {
        assertEquals(BANNER + PROMPT + "echo: a\n" + PROMPT, run("a\n.exit\nb\n"));
    }

    @Test
    void exitIsRecognisedWithSurroundingSpaces() throws IOException {
        assertEquals(BANNER + PROMPT, run("  .exit  \n"));
    }

    @Test
    void textThatOnlyStartsLikeExitIsJustEchoed() throws IOException {
        assertEquals(BANNER + PROMPT + "echo: .exitnow\n" + PROMPT, run(".exitnow\n.exit\n"));
    }

    @Test
    void blankAndSpaceOnlyLinesAreSkipped() throws IOException {
        assertEquals(BANNER + PROMPT + PROMPT + PROMPT + "echo: hello\n" + PROMPT, run("\n   \nhello\n.exit\n"));
    }

    @Test
    void leadingAndInnerSpacesAreKept() throws IOException {
        assertEquals(BANNER + PROMPT + "echo:    spaced   line\n" + PROMPT, run("   spaced   line\n.exit\n"));
    }

    @Test
    void windowsLineEndingsLeaveNoCarriageReturn() throws IOException {
        String output = run("hello\r\n.exit\r\n");
        assertEquals(BANNER + PROMPT + "echo: hello\n" + PROMPT, output);
        assertFalse(output.contains("\r"));
    }

    @Test
    void nonAsciiCharactersAreEchoedUnchanged() throws IOException {
        // Escape codes keep this source file plain ASCII: \u00e9 = e with acute accent, \u00fc = u with umlaut.
        String text = "caf\u00e9 na\u00efve \u00fcber";
        assertEquals(BANNER + PROMPT + "echo: " + text + "\n" + PROMPT, run(text + "\n.exit\n"));
    }

    @Test
    void endOfInputWithoutExitEndsCleanly() throws IOException {
        assertEquals(BANNER + PROMPT + "echo: hello\n" + PROMPT + "\n", run("hello\n"));
    }

    @Test
    void lastLineWithoutNewlineIsStillEchoed() throws IOException {
        assertEquals(BANNER + PROMPT + "echo: hello\n" + PROMPT + "\n", run("hello"));
    }

    @Test
    void emptyInputEndsCleanly() throws IOException {
        assertEquals(BANNER + PROMPT + "\n", run(""));
    }
}
