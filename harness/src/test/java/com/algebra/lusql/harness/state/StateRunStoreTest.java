package com.algebra.lusql.harness.state;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** P1.S1: the saved run state is written safely and read strictly. */
class StateRunStoreTest {

    private static final String HASH_A = "a".repeat(64);
    private static final String HASH_B = "0123456789abcdef".repeat(4);
    private static final Instant TIME = Instant.parse("2026-12-30T12:05:00Z");

    private static final String VALID = """
            {
              "version": 1,
              "phase": "P4",
              "stage": "P4.S1",
              "attempt": 2,
              "status": "running",
              "testFingerprints": {},
              "updatedAt": "2026-12-30T12:05:00Z"
            }
            """;

    private static Path write(Path dir, String text) throws IOException {
        Path file = dir.resolve("run.json");
        Files.writeString(file, text, StandardCharsets.UTF_8);
        return file;
    }

    private static StateException rejected(Path file) {
        return assertThrows(StateException.class, () -> new RunStateStore(file).load());
    }

    @Test
    void aSavedStateComesBackIdentical(@TempDir Path dir) throws IOException {
        RunStateStore store = new RunStateStore(dir.resolve("run.json"));
        RunState state = new RunState("P4", "P4.S1", 2, RunStatus.WAITING_FOR_APPROVAL,
                Map.of("src/test/A.java", HASH_A, "src/test/B.java", HASH_B), TIME);
        store.save(state);
        assertEquals(state, store.load().orElseThrow());
    }

    @Test
    void aStateWithoutAStageComesBackIdentical(@TempDir Path dir) throws IOException {
        RunStateStore store = new RunStateStore(dir.resolve("run.json"));
        RunState state = new RunState("P1", null, 0, RunStatus.IDLE, Map.of(), TIME);
        store.save(state);
        RunState loaded = store.load().orElseThrow();
        assertNull(loaded.stage());
        assertEquals(state, loaded);
    }

    @Test
    void everyStatusSurvivesTheRoundTrip(@TempDir Path dir) throws IOException {
        RunStateStore store = new RunStateStore(dir.resolve("run.json"));
        for (RunStatus status : RunStatus.values()) {
            RunState state = new RunState("P2", "P2.S1", 1, status, Map.of(), TIME);
            store.save(state);
            assertEquals(state, store.load().orElseThrow());
        }
    }

    @Test
    void saveWritesTheDocumentedFields(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("run.json");
        new RunStateStore(file).save(new RunState("P4", "P4.S1", 2, RunStatus.RUNNING, Map.of(), TIME));
        String text = Files.readString(file, StandardCharsets.UTF_8);
        assertTrue(text.contains("\"version\": 1"), text);
        assertTrue(text.contains("\"status\": \"running\""), text);
        assertTrue(text.contains("\"updatedAt\": \"2026-12-30T12:05:00Z\""), text);
        assertTrue(text.endsWith("\n"));
    }

    @Test
    void aMissingFileMeansNothingSavedYet(@TempDir Path dir) throws IOException {
        assertTrue(new RunStateStore(dir.resolve("run.json")).load().isEmpty());
    }

    @Test
    void aValidHandWrittenFileIsAccepted(@TempDir Path dir) throws IOException {
        RunState state = new RunStateStore(write(dir, VALID)).load().orElseThrow();
        assertEquals("P4.S1", state.stage());
        assertEquals(2, state.attempt());
        assertEquals(RunStatus.RUNNING, state.status());
    }

    @ParameterizedTest
    @ValueSource(strings = {"version", "phase", "stage", "attempt", "status", "testFingerprints", "updatedAt"})
    void aMissingFieldIsRejectedAndNamed(String field, @TempDir Path dir) throws IOException {
        com.google.gson.JsonObject object = com.google.gson.JsonParser.parseString(VALID).getAsJsonObject();
        object.remove(field);
        StateException error = rejected(write(dir, object.toString()));
        assertTrue(error.getMessage().contains("'" + field + "'"), error.getMessage());
    }

    @Test
    void anUnknownFieldIsRejected(@TempDir Path dir) throws IOException {
        StateException error = rejected(write(dir, VALID.replace("\"attempt\": 2,", "\"attempt\": 2, \"atempt\": 3,")));
        assertTrue(error.getMessage().contains("atempt"), error.getMessage());
    }

    @Test
    void wrongTypesAreRejected(@TempDir Path dir) throws IOException {
        rejected(write(dir, VALID.replace("\"attempt\": 2", "\"attempt\": \"2\"")));
        rejected(write(dir, VALID.replace("\"attempt\": 2", "\"attempt\": 2.5")));
        rejected(write(dir, VALID.replace("\"phase\": \"P4\"", "\"phase\": 4")));
        rejected(write(dir, VALID.replace("\"testFingerprints\": {}", "\"testFingerprints\": []")));
    }

    @Test
    void badValuesAreRejected(@TempDir Path dir) throws IOException {
        rejected(write(dir, VALID.replace("\"attempt\": 2", "\"attempt\": -1")));
        rejected(write(dir, VALID.replace("\"running\"", "\"flying\"")));
        rejected(write(dir, VALID.replace("\"running\"", "\"RUNNING\"")));
        rejected(write(dir, VALID.replace("\"phase\": \"P4\"", "\"phase\": \"four\"")));
        rejected(write(dir, VALID.replace("\"stage\": \"P4.S1\"", "\"stage\": \"S1\"")));
        rejected(write(dir, VALID.replace("\"updatedAt\": \"2026-12-30T12:05:00Z\"", "\"updatedAt\": \"yesterday\"")));
    }

    @Test
    void aStageThatBelongsToAnotherPhaseIsRejected(@TempDir Path dir) throws IOException {
        StateException error = rejected(write(dir, VALID.replace("\"stage\": \"P4.S1\"", "\"stage\": \"P5.S1\"")));
        assertTrue(error.getMessage().contains("does not belong"), error.getMessage());
        // P1 must not accept a stage of P10
        assertThrows(StateException.class, () -> new RunState("P1", "P10.S1", 0, RunStatus.IDLE, Map.of(), TIME));
    }

    @Test
    void badFingerprintsAreRejected(@TempDir Path dir) throws IOException {
        rejected(write(dir, VALID.replace("{}", "{\"a.java\": \"abc\"}")));
        rejected(write(dir, VALID.replace("{}", "{\"a.java\": \"" + "A".repeat(64) + "\"}")));
        rejected(write(dir, VALID.replace("{}", "{\"a.java\": 5}")));
        assertThrows(StateException.class,
                () -> new RunState("P1", null, 0, RunStatus.IDLE, Map.of(" ", HASH_A), TIME));
    }

    @Test
    void anotherFormatVersionIsRejected(@TempDir Path dir) throws IOException {
        StateException error = rejected(write(dir, VALID.replace("\"version\": 1", "\"version\": 2")));
        assertTrue(error.getMessage().contains("version"), error.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "not json", "[]", "{", "null", "42"})
    void textThatIsNotAStateObjectIsRejected(String text, @TempDir Path dir) throws IOException {
        rejected(write(dir, text));
    }

    @Test
    void theFingerprintsAreKeptInSortedOrder() {
        RunState state = new RunState("P1", null, 0, RunStatus.IDLE,
                Map.of("z.java", HASH_A, "a.java", HASH_B, "m.java", HASH_A), TIME);
        assertEquals(List.of("a.java", "m.java", "z.java"), List.copyOf(state.testFingerprints().keySet()));
    }

    @Test
    void theFingerprintMapCannotBeChangedFromOutside() {
        RunState state = new RunState("P1", null, 0, RunStatus.IDLE, Map.of("a.java", HASH_A), TIME);
        assertThrows(UnsupportedOperationException.class, () -> state.testFingerprints().put("b.java", HASH_B));
    }

    @Test
    void saveCreatesMissingFoldersAndLeavesNoTemporaryFile(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("state").resolve("deeper").resolve("run.json");
        new RunStateStore(file).save(new RunState("P1", null, 0, RunStatus.IDLE, Map.of(), TIME));
        assertTrue(Files.exists(file));
        try (Stream<Path> listing = Files.list(file.getParent())) {
            assertEquals(List.of("run.json"), listing.map(p -> p.getFileName().toString()).toList());
        }
    }

    @Test
    void saveReplacesTheOldStateCompletely(@TempDir Path dir) throws IOException {
        RunStateStore store = new RunStateStore(dir.resolve("run.json"));
        store.save(new RunState("P1", "P1.S1", 1, RunStatus.RUNNING, Map.of("a.java", HASH_A), TIME));
        RunState second = new RunState("P1", "P1.S2", 3, RunStatus.STOPPED, Map.of(), TIME.plusSeconds(60));
        store.save(second);
        assertEquals(second, store.load().orElseThrow());
        assertFalse(store.load().orElseThrow().testFingerprints().containsKey("a.java"));
    }

    @Test
    void anInvalidStateCannotBeCreated() {
        assertThrows(StateException.class, () -> new RunState(null, null, 0, RunStatus.IDLE, Map.of(), TIME));
        assertThrows(StateException.class, () -> new RunState("P1", null, 0, null, Map.of(), TIME));
        assertThrows(StateException.class, () -> new RunState("P1", null, 0, RunStatus.IDLE, null, TIME));
        assertThrows(StateException.class, () -> new RunState("P1", null, 0, RunStatus.IDLE, Map.of(), null));
        assertThrows(StateException.class, () -> new RunState("P1", null, -1, RunStatus.IDLE, Map.of(), TIME));
    }
}
