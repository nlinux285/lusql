package com.algebra.lusql.harness.approval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.harness.orchestrator.DryRun;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** P1.S4.T4: the command line way to start the practice run. */
class ReportDryRunCliTest {

    @TempDir
    Path root;

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();

    private int run(String... args) {
        return HarnessCli.run(args, root, new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8), Clock.systemUTC());
    }

    @Test
    void dryRunPrintsTheReportAndThePathsAndExitsZero() {
        assertEquals(0, run("--dry-run"), err.toString(StandardCharsets.UTF_8));
        String text = out.toString(StandardCharsets.UTF_8);
        assertTrue(text.contains("## Stage report: P0.S1"));
        assertTrue(text.contains("Outcome: GREEN"));
        assertTrue(text.contains("Trace: "));
        assertTrue(text.contains("Stage report file: "));
        assertEquals("", err.toString(StandardCharsets.UTF_8));
    }

    @Test
    void dryRunTakesNoOtherArguments() {
        assertEquals(2, run("--dry-run", "P1.S1"));
        assertTrue(err.toString(StandardCharsets.UTF_8).contains("takes no other arguments"));
    }

    @Test
    void theUsageMentionsDryRun() {
        assertEquals(2, run());
        assertTrue(err.toString(StandardCharsets.UTF_8).contains("--dry-run"));
    }

    // ---- --stage, with the toy project and the fake models ----

    private int runStage(String... args) throws java.io.IOException {
        out.reset();
        err.reset();
        DryRun.prepare(root);
        return HarnessCli.run(args, root, new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8), Clock.systemUTC(), r -> DryRun.prepare(root));
    }

    @Test
    void stageRunsTheStageAndPrintsTheReportButNeverApproves() throws Exception {
        assertEquals(0, runStage("--stage", "P0.S1"), err.toString(StandardCharsets.UTF_8));
        String text = out.toString(StandardCharsets.UTF_8);
        assertTrue(text.contains("## Stage report: P0.S1"));
        assertTrue(text.contains("Outcome: GREEN"));
        assertTrue(text.contains("Trace: traces/dry-run.jsonl"));
        assertTrue(Files.exists(root.resolve("reports/P0.S1-dry-run.md")));
        assertTrue(!new ApprovalStore(root.resolve("state/approvals.json")).isApproved("P0.S1"));
    }

    @Test
    void stageWithAnUnknownStageFormFailsWithAnError() throws Exception {
        assertEquals(1, runStage("--stage", "P0.S7"));
        assertTrue(err.toString(StandardCharsets.UTF_8).startsWith("error:"), err.toString(StandardCharsets.UTF_8));
    }

    @Test
    void stageIsRefusedByTheStartGuardWhenAStageIsStillWaiting() throws Exception {
        assertEquals(0, runStage("--stage", "P0.S1"));
        assertEquals(1, HarnessCli.run(new String[] {"--stage", "P0.S1"}, root,
                new PrintStream(out, true, StandardCharsets.UTF_8), new PrintStream(err, true, StandardCharsets.UTF_8),
                Clock.systemUTC(), r -> DryRun.prepare(root)));
        assertTrue(err.toString(StandardCharsets.UTF_8).contains("waiting"));
    }
}
