package com.algebra.lusql.harness.memory;

import static org.junit.jupiter.api.Assertions.*;

import com.algebra.lusql.harness.io.Sha256;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class P2S4ResumeTest {
    private static final String STAGE = "P2.S4";
    private static final List<String> TASKS = List.of("P2.S4.T1", "P2.S4.T2", "P2.S4.T3", "P2.S4.T4");
    private static final String PLAN = h("plan-v1");
    private static final Instant AT = Instant.parse("2026-12-31T10:00:00Z");

    @TempDir
    Path dir;

    private static String h(String s) {
        return Sha256.hex(s.getBytes(StandardCharsets.UTF_8));
    }

    private static Map<String, String> files() {
        return Map.of("src/a.txt", h("a"));
    }

    private static Checkpoint cp(String task, String result) {
        return new Checkpoint(STAGE, task, result, List.of("src/a.txt"), PLAN, files(), "test", AT, "note");
    }

    private static ResumePlanner.Resume resume(CheckpointStore store) throws IOException {
        return ResumePlanner.resume(store, STAGE, TASKS, PLAN, files());
    }

    @Test
    void killAndResumeContinuesFromDisk() throws IOException {
        CheckpointStore a = new CheckpointStore(dir);
        a.save(cp("P2.S4.T1", "pass"));
        a.save(cp("P2.S4.T2", "pass"));
        a = null;

        ResumePlanner.Resume r = resume(new CheckpointStore(dir));
        assertEquals(ResumePlanner.Kind.CONTINUE, r.kind());
        assertEquals("P2.S4.T3", r.nextTask());
        assertTrue(r.problems().isEmpty());

        Files.writeString(dir.resolve("P2.S4.T3.tmp"), "{\"version\":1,\"stage\":\"P2.S4\",\"ta", StandardCharsets.UTF_8);
        r = resume(new CheckpointStore(dir));
        assertEquals(ResumePlanner.Kind.CONTINUE, r.kind());
        assertEquals("P2.S4.T3", r.nextTask());

        Files.writeString(dir.resolve("P2.S4.T3.json"), "{ half", StandardCharsets.UTF_8);
        ResumePlanner.Resume c = assertDoesNotThrow(() -> resume(new CheckpointStore(dir)));
        assertEquals(ResumePlanner.Kind.CONFLICT, c.kind());
        assertNull(c.nextTask());
        assertFalse(c.problems().isEmpty());
    }

    @Test
    void allPassingIsComplete() throws IOException {
        CheckpointStore s = new CheckpointStore(dir);
        for (String t : TASKS) {
            s.save(cp(t, "pass"));
        }
        ResumePlanner.Resume r = resume(new CheckpointStore(dir));
        assertEquals(ResumePlanner.Kind.COMPLETE, r.kind());
        assertNull(r.nextTask());
        assertTrue(r.problems().isEmpty());
    }

    @Test
    void noCheckpointsIsFresh() throws IOException {
        ResumePlanner.Resume r = resume(new CheckpointStore(dir));
        assertEquals(ResumePlanner.Kind.FRESH, r.kind());
        assertEquals("P2.S4.T1", r.nextTask());
        assertTrue(r.problems().isEmpty());
    }

    @Test
    void failedTaskIsRetried() throws IOException {
        CheckpointStore s = new CheckpointStore(dir);
        s.save(cp("P2.S4.T1", "pass"));
        s.save(cp("P2.S4.T2", "pass"));
        s.save(cp("P2.S4.T3", "fail"));
        ResumePlanner.Resume r = resume(new CheckpointStore(dir));
        assertEquals(ResumePlanner.Kind.CONTINUE, r.kind());
        assertEquals("P2.S4.T3", r.nextTask());
    }

    @Test
    void staleWhenPlanOrFilesChanged() throws IOException {
        CheckpointStore s = new CheckpointStore(dir);
        s.save(cp("P2.S4.T1", "pass"));
        s.save(cp("P2.S4.T2", "pass"));

        ResumePlanner.Resume r = ResumePlanner.resume(s, STAGE, TASKS, h("plan-v2"), files());
        assertEquals(ResumePlanner.Kind.STALE, r.kind());
        assertNull(r.nextTask());
        assertFalse(r.problems().isEmpty());

        r = ResumePlanner.resume(s, STAGE, TASKS, PLAN, Map.of("src/a.txt", h("changed")));
        assertEquals(ResumePlanner.Kind.STALE, r.kind());
        assertFalse(r.problems().isEmpty());

        r = ResumePlanner.resume(s, STAGE, TASKS, PLAN, Map.of());
        assertEquals(ResumePlanner.Kind.STALE, r.kind());
        assertFalse(r.problems().isEmpty());

        r = ResumePlanner.resume(s, STAGE, TASKS, PLAN, files());
        assertEquals(ResumePlanner.Kind.CONTINUE, r.kind());
        assertEquals("P2.S4.T3", r.nextTask());
    }

    @Test
    void conflictOnGapOrUnknownTask() throws IOException {
        CheckpointStore s = new CheckpointStore(dir);
        s.save(cp("P2.S4.T3", "pass"));
        ResumePlanner.Resume r = resume(s);
        assertEquals(ResumePlanner.Kind.CONFLICT, r.kind());
        assertNull(r.nextTask());
        assertFalse(r.problems().isEmpty());

        CheckpointStore o = new CheckpointStore(dir.resolve("other"));
        o.save(cp("P2.S4.T1", "pass"));
        o.save(cp("P2.S4.T9", "pass"));
        r = resume(o);
        assertEquals(ResumePlanner.Kind.CONFLICT, r.kind());
        assertNull(r.nextTask());
        assertFalse(r.problems().isEmpty());
    }

    @Test
    void exclusionRulesAndRedaction() throws IOException {
        CheckpointStore s = new CheckpointStore(dir);
        List<String> paths = List.of("src/a.txt", ".env", "keys/id_rsa", "../x", "/etc/x", "a\\b");
        Map<String, String> hashes = new HashMap<>();
        for (String p : paths) {
            hashes.put(p, h(p));
        }
        String note = "deploy key sk-FAKEFAKEFAKEFAKEFAKE1234 and password=hunter2hunter2 done";
        Checkpoint saved = s.save(new Checkpoint(STAGE, "P2.S4.T1", "pass", paths, PLAN, hashes, "test", AT, note));
        assertEquals(List.of("src/a.txt"), saved.filesTouched());
        assertEquals(Set.of("src/a.txt"), saved.fileHashes().keySet());
        assertFalse(saved.note().contains("sk-FAKEFAKEFAKEFAKEFAKE1234"));
        assertFalse(saved.note().contains("hunter2hunter2"));

        String text = Files.readString(dir.resolve("P2.S4.T1.json"), StandardCharsets.UTF_8);
        assertTrue(text.contains("src/a.txt"));
        assertFalse(text.contains(".env"));
        assertFalse(text.contains("id_rsa"));
        assertFalse(text.contains("../x"));
        assertFalse(text.contains("etc/x"));
        assertFalse(text.contains("sk-FAKEFAKEFAKEFAKEFAKE1234"));
        assertFalse(text.contains("hunter2hunter2"));
        assertTrue(text.contains("[REDACTED]"));

        assertEquals(saved, s.load("P2.S4.T1").orElseThrow());

        Checkpoint longNote = s.save(new Checkpoint(STAGE, "P2.S4.T2", "pass", List.of(), PLAN, Map.of(), "test", AT, "word ".repeat(400)));
        assertEquals(500, longNote.note().length());
    }

    @Test
    void saveTwiceLeavesOneFileAndNoTmp() throws IOException {
        CheckpointStore s = new CheckpointStore(dir);
        s.save(cp("P2.S4.T1", "pass"));
        s.save(new Checkpoint(STAGE, "P2.S4.T1", "fail", List.of("src/a.txt"), PLAN, files(), "test", AT, "second"));
        try (Stream<Path> st = Files.list(dir)) {
            List<String> names = st.map(p -> p.getFileName().toString()).toList();
            assertEquals(List.of("P2.S4.T1.json"), names);
        }
        Checkpoint c = s.load("P2.S4.T1").orElseThrow();
        assertEquals("second", c.note());
        assertEquals("fail", c.testResult());
        assertTrue(s.load("P2.S4.T2").isEmpty());
    }

    @Test
    void recordRejectsBadInput() {
        assertThrows(IllegalArgumentException.class,
                () -> new Checkpoint("P2-S4", "P2.S4.T1", "pass", List.of(), PLAN, Map.of(), "test", AT, null));
        assertThrows(IllegalArgumentException.class,
                () -> new Checkpoint(STAGE, "P2.S3.T1", "pass", List.of(), PLAN, Map.of(), "test", AT, null));
        assertThrows(IllegalArgumentException.class,
                () -> new Checkpoint(STAGE, "P2.S4.T1", "ok", List.of(), PLAN, Map.of(), "test", AT, null));
        assertThrows(IllegalArgumentException.class,
                () -> new Checkpoint(STAGE, "P2.S4.T1", "pass", List.of(), " ", Map.of(), "test", AT, null));
        assertEquals("", new Checkpoint(STAGE, "P2.S4.T1", "none", List.of(), PLAN, Map.of(), "test", AT, null).note());
    }

    @Test
    void selectiveRetrievalIgnoresOtherStagesAndSortsNumerically() throws IOException {
        Files.writeString(dir.resolve("P2.S3.T1.json"), "{ broken", StandardCharsets.UTF_8);
        CheckpointStore s = new CheckpointStore(dir);
        s.save(cp("P2.S4.T10", "pass"));
        s.save(cp("P2.S4.T2", "pass"));
        List<Checkpoint> list = s.loadStage(STAGE);
        assertEquals(List.of("P2.S4.T2", "P2.S4.T10"), list.stream().map(Checkpoint::task).toList());
    }
}
