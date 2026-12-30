package com.algebra.lusql.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** Stage P0.S3: the line handler decides, for one line, whether to print, skip or stop. */
class EchoLineHandlerTest {

    private final LineHandler handler = new EchoLineHandler();

    @Test
    void normalLineIsEchoed() {
        assertEquals(LineResult.print("echo: hello"), handler.handle("hello"));
    }

    @Test
    void leadingAndInnerSpacesAreKept() {
        assertEquals(LineResult.print("echo:    spaced   line"), handler.handle("   spaced   line"));
    }

    @Test
    void nonAsciiCharactersAreKept() {
        // Escape codes keep this source file plain ASCII: \u00e9 = e with acute accent, \u00fc = u with umlaut.
        String text = "caf\u00e9 na\u00efve \u00fcber";
        assertEquals(LineResult.print("echo: " + text), handler.handle(text));
    }

    @Test
    void emptyLineIsSkipped() {
        assertEquals(LineResult.skip(), handler.handle(""));
    }

    @Test
    void spaceOnlyAndTabOnlyLinesAreSkipped() {
        assertEquals(LineResult.skip(), handler.handle("   "));
        assertEquals(LineResult.skip(), handler.handle("\t"));
    }

    @Test
    void exitCommandStops() {
        assertEquals(LineResult.exit(), handler.handle(".exit"));
    }

    @Test
    void exitCommandWithSurroundingSpacesStops() {
        assertEquals(LineResult.exit(), handler.handle("  .exit  "));
    }

    @Test
    void textThatOnlyStartsLikeExitIsEchoed() {
        assertEquals(LineResult.print("echo: .exitnow"), handler.handle(".exitnow"));
    }
}
