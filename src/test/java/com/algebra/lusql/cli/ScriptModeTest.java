package com.algebra.lusql.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Stage P0.S3: Main in script mode, with real temporary files, and its error paths. */
class ScriptModeTest {

    @TempDir
    Path dir;

    private record Outcome(int code, String out, String err) { }

    private static Outcome runMain(byte[] stdin, String... args) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int code = Main.run(args, new ByteArrayInputStream(stdin), new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));
        return new Outcome(code, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    private Outcome runScript(byte[] fileBytes) throws IOException {
        Path file = dir.resolve("script.sql");
        Files.write(file, fileBytes);
        return runMain(new byte[0], file.toString());
    }

    private Outcome runScript(String fileText) throws IOException {
        return runScript(fileText.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void normalLinesAreEchoed() throws IOException {
        Outcome result = runScript("hello\nsecond line\n");
        assertEquals("echo: hello\necho: second line\n", result.out());
        assertEquals("", result.err());
        assertEquals(0, result.code());
    }

    @Test
    void printsNoBannerAndNoPrompt() throws IOException {
        Outcome result = runScript("hello\n");
        assertFalse(result.out().contains("lusql"));
        assertEquals("echo: hello\n", result.out());
    }

    @Test
    void blankAndSpaceOnlyLinesAreSkipped() throws IOException {
        assertEquals("echo: a\necho: b\n", runScript("a\n\n   \nb\n").out());
    }

    @Test
    void leadingAndInnerSpacesAreKept() throws IOException {
        assertEquals("echo:    spaced   line\n", runScript("   spaced   line\n").out());
    }

    @Test
    void exitInTheMiddleStopsReading() throws IOException {
        Outcome result = runScript("a\n.exit\nb\n");
        assertEquals("echo: a\n", result.out());
        assertEquals(0, result.code());
    }

    @Test
    void textThatOnlyStartsLikeExitIsEchoed() throws IOException {
        assertEquals("echo: .exitnow\n", runScript(".exitnow\n").out());
    }

    @Test
    void lastLineWithoutNewlineIsStillProcessed() throws IOException {
        assertEquals("echo: a\necho: b\n", runScript("a\nb").out());
    }

    @Test
    void windowsLineEndingsLeaveNoCarriageReturn() throws IOException {
        Outcome result = runScript("a\r\nb\r\n");
        assertEquals("echo: a\necho: b\n", result.out());
        assertFalse(result.out().contains("\r"));
    }

    @Test
    void nonAsciiCharactersAreReadAndWrittenAsUtf8() throws IOException {
        // Escape codes keep this source file plain ASCII: \u00e9 = e with acute accent, \u00fc = u with umlaut.
        String text = "caf\u00e9 na\u00efve \u00fcber";
        assertEquals("echo: " + text + "\n", runScript(text + "\n").out());
    }

    @Test
    void byteOrderMarkAtTheStartOfTheFileIsIgnored() throws IOException {
        byte[] bom = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
        byte[] text = "hello\n".getBytes(StandardCharsets.UTF_8);
        byte[] file = new byte[bom.length + text.length];
        System.arraycopy(bom, 0, file, 0, bom.length);
        System.arraycopy(text, 0, file, bom.length, text.length);
        assertEquals("echo: hello\n", runScript(file).out());
    }

    @Test
    void emptyFilePrintsNothingAndSucceeds() throws IOException {
        Outcome result = runScript("");
        assertEquals("", result.out());
        assertEquals("", result.err());
        assertEquals(0, result.code());
    }

    @Test
    void fileWithOnlyBlankLinesPrintsNothingAndSucceeds() throws IOException {
        Outcome result = runScript("\n  \n\n");
        assertEquals("", result.out());
        assertEquals(0, result.code());
    }

    @Test
    void missingFileGivesErrorAndNonZeroExitCode() throws IOException {
        String missing = dir.resolve("nofile.sql").toString();
        Outcome result = runMain(new byte[0], missing);
        assertEquals("", result.out());
        assertEquals("error: cannot read file '" + missing + "'\n", result.err());
        assertEquals(1, result.code());
    }

    @Test
    void directoryInsteadOfFileGivesTheSameError() throws IOException {
        Outcome result = runMain(new byte[0], dir.toString());
        assertEquals("error: cannot read file '" + dir + "'\n", result.err());
        assertEquals(1, result.code());
    }

    @Test
    void impossibleFileNameGivesTheSameError() throws IOException {
        Outcome result = runMain(new byte[0], "no*such?name.sql");
        assertEquals("error: cannot read file 'no*such?name.sql'\n", result.err());
        assertEquals(1, result.code());
    }

    @Test
    void fileThatIsNotValidUtf8GivesTheSameError() throws IOException {
        Outcome result = runScript(new byte[] {'a', '\n', (byte) 0xC3, 0x28, '\n'});
        assertTrue(result.err().startsWith("error: cannot read file '"));
        assertEquals(1, result.code());
    }

    @Test
    void twoArgumentsGiveAnErrorAndNonZeroExitCode() throws IOException {
        Outcome result = runMain(new byte[0], "a.sql", "b.sql");
        assertEquals("", result.out());
        assertEquals("error: expected at most one file argument\n", result.err());
        assertEquals(1, result.code());
    }

    @Test
    void noArgumentStartsTheInteractiveShell() throws IOException {
        Outcome result = runMain("hello\n.exit\n".getBytes(StandardCharsets.UTF_8));
        assertEquals(
                "lusql - a small SQL database\nType .exit to quit.\nlusql> echo: hello\nlusql> ", result.out());
        assertEquals(0, result.code());
    }
}
