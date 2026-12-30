package com.algebra.lusql.harness.gate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** P1.S3.T6 (dispute note storage) and the snapshot that tells whether two fix attempts differ. */
class GateDisputeAndSnapshotTest {

    @TempDir
    Path dir;

    private static final Instant TIME = Instant.parse("2026-12-30T12:00:00Z");
    private static final String VALID = """
            {
              "stage": "P4.S1",
              "test": "src/test/TypeTest.java",
              "reason": "accepts(null) must be true but the interface says null is not a value",
              "filedAt": "2026-12-30T12:00:00Z"
            }
            """;

    // ---- DisputeStore ----

    @Test
    void aDisputeNoteSurvivesSavingAndLoading() throws IOException {
        DisputeStore store = new DisputeStore(dir.resolve("state/dispute.json"));
        DisputeNote note = new DisputeNote("P4.S1", "src/test/TypeTest.java", "caf\u00e9 reason", TIME);
        store.save(note);
        assertEquals(note, store.load().orElseThrow());
    }

    @Test
    void noFileMeansNoDispute() throws IOException {
        assertTrue(new DisputeStore(dir.resolve("dispute.json")).load().isEmpty());
    }

    @Test
    void clearRemovesTheDisputeAndIsHarmlessWhenThereIsNone() throws IOException {
        DisputeStore store = new DisputeStore(dir.resolve("dispute.json"));
        store.clear();
        store.save(new DisputeNote("P4.S1", "t", "r", TIME));
        store.clear();
        assertTrue(store.load().isEmpty());
        assertTrue(Files.notExists(dir.resolve("dispute.json")));
    }

    @Test
    void aValidHandWrittenFileIsRead() throws IOException {
        Path file = dir.resolve("dispute.json");
        Files.writeString(file, VALID, StandardCharsets.UTF_8);
        assertEquals("src/test/TypeTest.java", new DisputeStore(file).load().orElseThrow().test());
    }

    @ParameterizedTest
    @ValueSource(strings = {"stage", "test", "reason", "filedAt"})
    void aMissingFieldIsRejected(String field) throws IOException {
        com.google.gson.JsonObject object = com.google.gson.JsonParser.parseString(VALID).getAsJsonObject();
        object.remove(field);
        Path file = dir.resolve("dispute.json");
        Files.writeString(file, object.toString(), StandardCharsets.UTF_8);
        GateException error = assertThrows(GateException.class, () -> new DisputeStore(file).load());
        assertTrue(error.getMessage().contains("'" + field + "'"), error.getMessage());
    }

    @Test
    void unknownFieldsBadTimesAndBrokenJsonAreRejected() throws IOException {
        Path file = dir.resolve("dispute.json");
        DisputeStore store = new DisputeStore(file);
        Files.writeString(file, VALID.replace("\"stage\"", "\"extra\": 1, \"stage\""), StandardCharsets.UTF_8);
        assertThrows(GateException.class, store::load);
        Files.writeString(file, VALID.replace("2026-12-30T12:00:00Z", "yesterday"), StandardCharsets.UTF_8);
        assertThrows(GateException.class, store::load);
        Files.writeString(file, "not json", StandardCharsets.UTF_8);
        assertThrows(GateException.class, store::load);
        Files.writeString(file, "", StandardCharsets.UTF_8);
        assertThrows(GateException.class, store::load);
    }

    @Test
    void aDisputeNoteNeedsAllItsParts() {
        assertThrows(GateException.class, () -> new DisputeNote("", "t", "r", TIME));
        assertThrows(GateException.class, () -> new DisputeNote("P1.S1", " ", "r", TIME));
        assertThrows(GateException.class, () -> new DisputeNote("P1.S1", "t", null, TIME));
        assertThrows(GateException.class, () -> new DisputeNote("P1.S1", "t", "r", null));
    }

    // ---- ProjectSnapshot ----

    private void put(String relative, String text) throws IOException {
        Path file = dir.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }

    private String snapshot() throws IOException {
        return ProjectSnapshot.hash(dir, List.of("src/main/**", "src/test/**"));
    }

    @Test
    void theSameFilesGiveTheSameSnapshot() throws IOException {
        put("src/main/A.java", "x");
        assertEquals(snapshot(), snapshot());
    }

    @Test
    void anyChangeToAWritableFileChangesTheSnapshot() throws IOException {
        put("src/main/A.java", "x");
        String before = snapshot();
        put("src/main/A.java", "y");
        assertNotEquals(before, snapshot());
    }

    @Test
    void anAddedOrDeletedWritableFileChangesTheSnapshot() throws IOException {
        put("src/main/A.java", "x");
        String one = snapshot();
        put("src/main/B.java", "x");
        String two = snapshot();
        assertNotEquals(one, two);
        Files.delete(dir.resolve("src/main/B.java"));
        assertEquals(one, snapshot());
    }

    @Test
    void filesOutsideTheWritablePatternsAndBuildOutputDoNotChangeTheSnapshot() throws IOException {
        put("src/main/A.java", "x");
        String before = snapshot();
        put("README.md", "changed");
        put("build/classes/A.class", "junk");
        assertEquals(before, snapshot());
    }

    @Test
    void movingContentBetweenFilesChangesTheSnapshot() throws IOException {
        put("src/main/A.java", "x");
        put("src/main/B.java", "y");
        String before = snapshot();
        put("src/main/A.java", "y");
        put("src/main/B.java", "x");
        assertNotEquals(before, snapshot());
    }
}
