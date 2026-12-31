package com.algebra.lusql.harness.orchestrator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.harness.gate.StageOutcome;
import com.algebra.lusql.harness.io.Sha256;
import com.algebra.lusql.harness.memory.Checkpoint;
import com.algebra.lusql.harness.memory.CheckpointStore;
import com.algebra.lusql.harness.trace.TraceEvent;
import com.algebra.lusql.harness.trace.TraceReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class P2S10ResumePlugTest {

    @TempDir
    Path dir;

    @TempDir
    Path dir2;

    private static boolean hasResumeEvent(Path tracePath, String prefix) throws Exception {
        List<TraceEvent> events = TraceReader.read(tracePath);
        for (TraceEvent e : events) {
            if ("resume".equals(e.tool()) && e.result() != null && e.result().startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    @Test
    void aGreenRunSavesACheckpointAndReportsFresh() throws Exception {
        var summary = DryRun.run(dir);
        assertEquals(StageOutcome.GREEN, summary.result().outcome());
        assertTrue(Files.exists(dir.resolve("state").resolve("checkpoints").resolve("P0.S1.T1.json")));
        Checkpoint cp = new CheckpointStore(dir.resolve("state").resolve("checkpoints")).load("P0.S1.T1").orElseThrow();
        assertEquals("pass", cp.testResult());
        assertEquals("harness", cp.source());
        assertTrue(cp.filesTouched().contains("src/main/hello.txt"));
        assertEquals(Sha256.hex(Files.readAllBytes(dir.resolve("contracts").resolve("P0.S1.json"))), cp.planHash());
        assertTrue(hasResumeEvent(summary.tracePath(), "FRESH"));
    }

    @Test
    void aStaleCheckpointIsReportedButDoesNotStopTheRun() throws Exception {
        HarnessServices services = DryRun.prepare(dir2);
        CheckpointStore store = new CheckpointStore(dir2.resolve("state").resolve("checkpoints"));
        String wrong = Sha256.hex("some other plan".getBytes(StandardCharsets.UTF_8));
        store.save(new Checkpoint("P0.S1", "P0.S1.T1", "pass", List.of(), wrong, Map.of(), "harness",
                Instant.parse("2026-01-01T00:00:00Z"), "old"));
        var summary = new StageRunner(dir2, services).run(DryRun.STAGE_ID);
        assertEquals(StageOutcome.GREEN, summary.result().outcome());
        assertTrue(hasResumeEvent(summary.tracePath(), "STALE"));
        Checkpoint cp = store.load("P0.S1.T1").orElseThrow();
        assertEquals(Sha256.hex(Files.readAllBytes(dir2.resolve("contracts").resolve("P0.S1.json"))), cp.planHash());
    }
}
