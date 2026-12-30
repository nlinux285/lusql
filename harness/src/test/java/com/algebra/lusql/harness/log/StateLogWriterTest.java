package com.algebra.lusql.harness.log;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** P1.S1.T3: LOG.md can only grow; editing an old entry is detected and refused. */
class StateLogWriterTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-30T12:05:00Z"), ZoneOffset.UTC);

    @TempDir
    Path dir;

    Path log;
    Path checkpoint;
    LogWriter writer;

    @BeforeEach
    void setUp() {
        log = dir.resolve("LOG.md");
        checkpoint = dir.resolve("log.checkpoint.json");
        writer = new LogWriter(log, checkpoint, CLOCK);
    }

    private static LogEntry entry(String id) {
        return new LogEntry(id, "orchestrator", "Did " + id, List.of("a.txt", "b.txt"), "gradlew test: pass", 1,
                "none");
    }

    private String text() throws IOException {
        return Files.readString(log, StandardCharsets.UTF_8);
    }

    private void replaceInLog(String from, String to) throws IOException {
        Files.writeString(log, text().replace(from, to), StandardCharsets.UTF_8);
    }

    @Test
    void anEntryHasTheAgreedFormat() throws IOException {
        writer.append(entry("P1.S1.T1"));
        assertEquals("### 2026-12-30 12:05 | P1.S1.T1 | orchestrator\n"
                + "- Action: Did P1.S1.T1\n"
                + "- Files changed: a.txt, b.txt\n"
                + "- Test run: gradlew test: pass\n"
                + "- Attempts: 1\n"
                + "- Decisions or deviations: none\n", text());
    }

    @Test
    void anEmptyFileListIsWrittenAsNone() throws IOException {
        writer.append(new LogEntry("X", "a", "act", List.of(), "t", 0, "d"));
        assertTrue(text().contains("- Files changed: none\n"));
    }

    @Test
    void appendingKeepsOldContentUnchangedAndAddsOneBlankLine() throws IOException {
        Files.writeString(log, "# Log\n\nold text\n", StandardCharsets.UTF_8);
        writer.append(entry("A"));
        String after = text();
        assertTrue(after.startsWith("# Log\n\nold text\n\n### 2026-12-30 12:05 | A | orchestrator\n"), after);
    }

    @Test
    void separationWorksWithoutTrailingNewlineAndWithWindowsLineEndings() throws IOException {
        Files.writeString(log, "old", StandardCharsets.UTF_8);
        writer.append(entry("A"));
        assertTrue(text().startsWith("old\n\n### "));

        Path other = dir.resolve("LOG2.md");
        Files.writeString(other, "old\r\n", StandardCharsets.UTF_8);
        new LogWriter(other, dir.resolve("cp2.json"), CLOCK).append(entry("B"));
        assertTrue(Files.readString(other, StandardCharsets.UTF_8).startsWith("old\r\n\n### "));

        Path third = dir.resolve("LOG3.md");
        Files.writeString(third, "old\n\n", StandardCharsets.UTF_8);
        new LogWriter(third, dir.resolve("cp3.json"), CLOCK).append(entry("C"));
        assertTrue(Files.readString(third, StandardCharsets.UTF_8).startsWith("old\n\n### "));
    }

    @Test
    void twoAppendsKeepTheirOrder() throws IOException {
        writer.append(entry("FIRST"));
        writer.append(entry("SECOND"));
        String all = text();
        assertTrue(all.indexOf("FIRST") < all.indexOf("SECOND"));
        assertTrue(all.contains("\n\n### 2026-12-30 12:05 | SECOND"));
        assertDoesNotThrow(writer::verify);
    }

    @Test
    void anEditedOldEntryIsDetectedAndNothingIsWritten() throws IOException {
        writer.append(entry("FIRST"));
        writer.append(entry("SECOND"));
        replaceInLog("Did FIRST", "Did something else");
        byte[] tampered = Files.readAllBytes(log);

        LogTamperedException error = assertThrows(LogTamperedException.class, () -> writer.append(entry("THIRD")));
        assertTrue(error.getMessage().contains("append-only"), error.getMessage());
        assertArrayEquals(tampered, Files.readAllBytes(log));
        assertThrows(LogTamperedException.class, writer::verify);
    }

    @Test
    void aSingleChangedCharacterIsDetected() throws IOException {
        writer.append(entry("FIRST"));
        writer.append(entry("SECOND"));
        replaceInLog("Attempts: 1", "Attempts: 2");
        assertThrows(LogTamperedException.class, () -> writer.append(entry("THIRD")));
    }

    @Test
    void aTruncatedLogIsRefused() throws IOException {
        writer.append(entry("FIRST"));
        writer.append(entry("SECOND"));
        byte[] all = Files.readAllBytes(log);
        Files.write(log, java.util.Arrays.copyOf(all, all.length / 2));
        assertThrows(LogTamperedException.class, () -> writer.append(entry("THIRD")));
    }

    @Test
    void aDeletedLogIsRefusedWhileACheckpointExists() throws IOException {
        writer.append(entry("FIRST"));
        Files.delete(log);
        assertThrows(LogTamperedException.class, () -> writer.append(entry("SECOND")));
        assertFalse(Files.exists(log));
    }

    @Test
    void textAddedAtTheEndByHandIsAccepted() throws IOException {
        writer.append(entry("FIRST"));
        Files.writeString(log, text() + "\nA note written by a person.\n", StandardCharsets.UTF_8);
        assertDoesNotThrow(writer::verify);
        writer.append(entry("SECOND"));
        assertTrue(text().contains("A note written by a person."));
        assertDoesNotThrow(writer::verify);
    }

    @Test
    void anExistingLogWithoutACheckpointBecomesTheBaseline() throws IOException {
        Files.writeString(log, "# Log\n\n### old entry\n", StandardCharsets.UTF_8);
        writer.append(entry("FIRST"));
        assertTrue(Files.exists(checkpoint));
        replaceInLog("old entry", "changed entry");
        assertThrows(LogTamperedException.class, () -> writer.append(entry("SECOND")));
    }

    @Test
    void aMissingLogAndCheckpointStartFresh() throws IOException {
        assertDoesNotThrow(writer::verify);
        writer.append(entry("FIRST"));
        assertTrue(text().startsWith("### 2026-12-30 12:05 | FIRST"));
    }

    @Test
    void aBrokenCheckpointIsRefused() throws IOException {
        writer.append(entry("FIRST"));
        Files.writeString(checkpoint, "not json", StandardCharsets.UTF_8);
        assertThrows(LogTamperedException.class, () -> writer.append(entry("SECOND")));
        Files.writeString(checkpoint, "{\"length\": 3}", StandardCharsets.UTF_8);
        assertThrows(LogTamperedException.class, writer::verify);
        Files.writeString(checkpoint, "{\"length\": 3, \"sha256\": \"00\", \"extra\": 1}", StandardCharsets.UTF_8);
        assertThrows(LogTamperedException.class, writer::verify);
    }

    @Test
    void verifyDoesNotWriteAnything() throws IOException {
        writer.append(entry("FIRST"));
        byte[] logBytes = Files.readAllBytes(log);
        byte[] checkpointBytes = Files.readAllBytes(checkpoint);
        writer.verify();
        assertArrayEquals(logBytes, Files.readAllBytes(log));
        assertArrayEquals(checkpointBytes, Files.readAllBytes(checkpoint));
    }

    @Test
    void textInsideAnEntryCannotFakeAnotherEntryHeader() throws IOException {
        writer.append(new LogEntry("A", "agent", "first line\n### 2026-01-01 00:00 | FAKE | x\nthird", List.of(),
                "t", 1, "d"));
        for (String line : text().split("\n")) {
            if (line.startsWith("### ")) {
                assertTrue(line.contains("| A |"), "unexpected header line: " + line);
            }
        }
        assertTrue(text().contains("- Action: first line\n  ### 2026-01-01 00:00 | FAKE | x\n  third\n"));
    }

    @Test
    void nonAsciiTextIsStoredAsUtf8() throws IOException {
        writer.append(new LogEntry("A", "agent", "caf\u00e9", List.of(), "t", 0, "d"));
        assertTrue(text().contains("caf\u00e9"));
        assertDoesNotThrow(writer::verify);
    }

    @Test
    void invalidEntriesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new LogEntry("", "a", "x", List.of(), "t", 0, "d"));
        assertThrows(IllegalArgumentException.class, () -> new LogEntry(null, "a", "x", List.of(), "t", 0, "d"));
        assertThrows(IllegalArgumentException.class, () -> new LogEntry("A|B", "a", "x", List.of(), "t", 0, "d"));
        assertThrows(IllegalArgumentException.class, () -> new LogEntry("A\nB", "a", "x", List.of(), "t", 0, "d"));
        assertThrows(IllegalArgumentException.class, () -> new LogEntry("A", " ", "x", List.of(), "t", 0, "d"));
        assertThrows(IllegalArgumentException.class, () -> new LogEntry("A", "a", " ", List.of(), "t", 0, "d"));
        assertThrows(IllegalArgumentException.class, () -> new LogEntry("A", "a", "x", null, "t", 0, "d"));
        assertThrows(IllegalArgumentException.class, () -> new LogEntry("A", "a", "x", List.of(), "t", -1, "d"));
        assertThrows(IllegalArgumentException.class, () -> new LogEntry("A", "a", "x", List.of(), "t", 0, null));
    }

    @Test
    void anInvalidEntryLeavesTheLogUntouched() throws IOException {
        writer.append(entry("FIRST"));
        byte[] before = Files.readAllBytes(log);
        assertThrows(IllegalArgumentException.class, () -> new LogEntry("A|B", "a", "x", List.of(), "t", 0, "d"));
        assertArrayEquals(before, Files.readAllBytes(log));
    }

    @Test
    void appendReallyAppendsEvenWhenTheFileGrewMeanwhile() throws IOException {
        writer.append(entry("FIRST"));
        Files.write(log, "\nextra\n".getBytes(StandardCharsets.UTF_8), StandardOpenOption.APPEND);
        writer.append(entry("SECOND"));
        assertTrue(text().contains("extra"));
        assertTrue(text().contains("SECOND"));
    }
}
