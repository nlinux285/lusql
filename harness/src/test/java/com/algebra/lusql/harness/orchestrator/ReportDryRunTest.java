package com.algebra.lusql.harness.orchestrator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.harness.approval.ApprovalDesk;
import com.algebra.lusql.harness.approval.ApprovalStore;
import com.algebra.lusql.harness.approval.StartRefusedException;
import com.algebra.lusql.harness.gate.DisputeStore;
import com.algebra.lusql.harness.gate.StageOutcome;
import com.algebra.lusql.harness.gate.TestLock;
import com.algebra.lusql.harness.log.LogWriter;
import com.algebra.lusql.harness.plan.PlanFile;
import com.algebra.lusql.harness.state.RunStateStore;
import com.algebra.lusql.harness.state.RunStatus;
import com.algebra.lusql.harness.trace.TraceEvent;
import com.algebra.lusql.harness.trace.TraceReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * P1.S4.T4: the end-to-end dry run. A toy Stage goes through the whole harness with the fake model and
 * the real shell: write phase, lock, a red gate, one fix attempt, a green gate, an independent review,
 * a trace, a Stage report, LOG.md entries and finally the human's approval.
 */
class ReportDryRunTest {

    @TempDir
    Path dir;

    private String read(String relative) throws IOException {
        return Files.readString(dir.resolve(relative), StandardCharsets.UTF_8);
    }

    @Test
    void theToyStageGoesGreenAfterOneFixAttemptAndWaitsForApproval() throws IOException {
        StageRunner.Summary summary = DryRun.run(dir);

        assertEquals(StageOutcome.GREEN, summary.result().outcome(), summary.result().message());
        assertEquals(1, summary.result().attemptsUsed(), "the first answer was wrong, so one fix attempt was needed");
        assertEquals("hi", read("src/main/hello.txt"));
        assertTrue(summary.result().review().approved());
        assertEquals(RunStatus.WAITING_FOR_APPROVAL,
                new RunStateStore(dir.resolve("state/run.json")).load().orElseThrow().status());
    }

    @Test
    void theTraceIsAProperTreeInWhichChildrenPointAtTheirParent() throws IOException {
        StageRunner.Summary summary = DryRun.run(dir);

        List<TraceEvent> events = TraceReader.read(summary.tracePath());
        TraceReader.requireValid(events);
        TraceEvent root = TraceReader.root(events);
        assertEquals("stage", root.tool());
        List<String> tools = events.stream().map(TraceEvent::tool).toList();
        for (String expected : List.of("write_phase", "write_file", "lock", "gate", "attempt", "read_file", "review", "done")) {
            assertTrue(tools.contains(expected), expected + " missing from " + tools);
        }
        TraceEvent attempt = events.stream().filter(e -> e.tool().equals("attempt")).findFirst().orElseThrow();
        assertEquals(root.id(), attempt.parentId());
        TraceEvent fixWrite = events.stream().filter(e -> e.parentId() != null && e.parentId().equals(attempt.id())
                && e.tool().equals("write_file")).findFirst().orElseThrow();
        assertTrue(fixWrite.result().contains("src/main/hello.txt"));
        assertEquals(events.stream().filter(e -> e.parentId() == null).count(), 1);
        long redGates = events.stream().filter(e -> e.tool().equals("gate") && e.result().startsWith("red")).count();
        long greenGates = events.stream().filter(e -> e.tool().equals("gate") && e.result().startsWith("green")).count();
        assertEquals(1, redGates);
        assertEquals(1, greenGates);
        assertTrue(root.tokens() > 0);
    }

    @Test
    void theStageReportIsWrittenInTheRequiredFormat() throws IOException {
        StageRunner.Summary summary = DryRun.run(dir);

        String report = Files.readString(summary.reportPath(), StandardCharsets.UTF_8);
        assertEquals(summary.report(), report);
        assertTrue(report.startsWith("## Stage report: P0.S1 "));
        for (String heading : List.of("**What I did:**", "**How to test it:**", "**Test results:**", "**How it fits:**",
                "**Problems or deviations:**", "**Next:**")) {
            assertTrue(report.contains(heading), heading);
        }
        assertTrue(report.trim().endsWith("Waiting for your approval to continue."));
        assertTrue(report.contains("Fix attempt 1"));
    }

    @Test
    void logMdHoldsTheRunAndTheEvidenceEntries() throws IOException {
        StageRunner.Summary summary = DryRun.run(dir);

        String log = read("LOG.md");
        assertTrue(log.contains("Gated run finished GREEN"));
        assertTrue(log.contains("Evidence for the run above: trace traces/dry-run.jsonl"));
        assertTrue(log.contains("reports/P0.S1-dry-run.md"));
        assertTrue(log.contains("Nothing is approved by this entry"));
        assertFalse(summary.result().outcome() != StageOutcome.GREEN);
        new LogWriter(dir.resolve("LOG.md"), dir.resolve("state/log.checkpoint.json"), Clock.systemUTC()).verify();
    }

    @Test
    void onlyTheHumanCanApproveAfterwardsAndThenTheStageCannotRunAgain() throws IOException {
        StageRunner.Summary summary = DryRun.run(dir);
        assertEquals(StageOutcome.GREEN, summary.result().outcome());

        Path state = dir.resolve("state");
        ApprovalStore approvals = new ApprovalStore(state.resolve("approvals.json"));
        assertFalse(approvals.isApproved("P0.S1"), "the run itself never approves");

        ApprovalDesk desk = new ApprovalDesk(dir, approvals, new RunStateStore(state.resolve("run.json")),
                new DisputeStore(state.resolve("dispute.json")),
                new LogWriter(dir.resolve("LOG.md"), state.resolve("log.checkpoint.json"), Clock.systemUTC()),
                new PlanFile(dir.resolve("PLAN.md")), TestLock.standard(), Clock.systemUTC());
        desk.approve("P0.S1");
        assertTrue(approvals.isApproved("P0.S1"));

        assertThrows(StartRefusedException.class, () -> new StageRunner(dir, servicesThatMustNotBeUsed()).run("P0.S1"));
    }

    @Test
    void aStageThatIsStillWaitingBlocksAnotherRun() throws IOException {
        DryRun.run(dir);
        StartRefusedException refused = assertThrows(StartRefusedException.class,
                () -> new StageRunner(dir, servicesThatMustNotBeUsed()).run("P0.S1"));
        assertTrue(refused.getMessage().contains("waiting"), refused.getMessage());
    }

    @Test
    void aMissingStageFormIsRefusedBeforeAnythingRuns() {
        assertThrows(IOException.class, () -> new StageRunner(dir, servicesThatMustNotBeUsed()).run("P0.S1"));
        assertFalse(Files.exists(dir.resolve("traces")));
    }

    private HarnessServices servicesThatMustNotBeUsed() {
        com.algebra.lusql.harness.agents.FakeModel model = new com.algebra.lusql.harness.agents.FakeModel();
        return new HarnessServices(model, model, com.algebra.lusql.harness.contract.ModelTier.MID,
                (command, timeout) -> {
                    throw new AssertionError("the shell must not be used: " + command);
                },
                new com.algebra.lusql.harness.gate.GateCommands("c", "a"), Clock.systemUTC(), () -> "unused");
    }
}
