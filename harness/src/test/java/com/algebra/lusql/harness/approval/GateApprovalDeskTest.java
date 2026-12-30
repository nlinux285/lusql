package com.algebra.lusql.harness.approval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.harness.gate.DisputeNote;
import com.algebra.lusql.harness.gate.DisputeStore;
import com.algebra.lusql.harness.gate.GateSupport.MutableClock;
import com.algebra.lusql.harness.gate.TestLock;
import com.algebra.lusql.harness.log.LogWriter;
import com.algebra.lusql.harness.plan.PlanFile;
import com.algebra.lusql.harness.state.RunState;
import com.algebra.lusql.harness.state.RunStateStore;
import com.algebra.lusql.harness.state.RunStatus;
import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** P1.S3.T5 and T6: stop for the human at the end of every Stage and Phase; approve, reject, decide disputes. */
class GateApprovalDeskTest {

    private static final Instant TIME = Instant.parse("2026-12-30T12:00:00Z");
    private static final String HASH = "a".repeat(64);

    @TempDir
    Path root;

    MutableClock clock = new MutableClock();
    ApprovalStore approvals;
    RunStateStore stateStore;
    DisputeStore disputes;
    ApprovalDesk desk;

    @BeforeEach
    void setUp() throws IOException {
        Path state = root.resolve("state");
        approvals = new ApprovalStore(state.resolve("approvals.json"));
        stateStore = new RunStateStore(state.resolve("run.json"));
        disputes = new DisputeStore(state.resolve("dispute.json"));
        Files.writeString(root.resolve("PLAN.md"), String.join("\n",
                "| P1.S1.T1 | a | b | done |",
                "| P1.S2.T1 | a | b | done |",
                "| P2.S1.T1 | a | b | todo |", ""), StandardCharsets.UTF_8);
        desk = new ApprovalDesk(root, approvals, stateStore, disputes,
                new LogWriter(root.resolve("LOG.md"), state.resolve("log.checkpoint.json"), clock),
                new PlanFile(root.resolve("PLAN.md")), TestLock.standard(), clock);
    }

    private void waiting(String phase, String stage) throws IOException {
        stateStore.save(new RunState(phase, stage, 1, RunStatus.WAITING_FOR_APPROVAL, Map.of("src/test/A.txt", HASH), TIME));
    }

    private String log() throws IOException {
        return Files.readString(root.resolve("LOG.md"), StandardCharsets.UTF_8);
    }

    // ---- approve ----

    @Test
    void approvingTheWaitingStageRecordsItLogsItAndLetsTheNextStageStart() throws IOException {
        waiting("P1", "P1.S1");
        String message = desk.approve("P1.S1");

        assertTrue(message.contains("Stage P1.S1 approved"));
        assertTrue(approvals.isApproved("P1.S1"));
        assertEquals(ApprovalStore.SOURCE_HARNESS, approvals.load().get("P1.S1").source());
        RunState after = stateStore.load().orElseThrow();
        assertEquals(RunStatus.IDLE, after.status());
        assertEquals(null, after.stage());
        assertEquals(Map.of("src/test/A.txt", HASH), after.testFingerprints());
        assertTrue(log().contains("| P1.S1 | human (via harness)"));
        assertTrue(log().contains("Approved P1.S1."));
    }

    @Test
    void approvingTheLastStageOfAPhaseMakesThePhaseWaitForApproval() throws IOException {
        approvals.approve("P1.S1", ApprovalStore.SOURCE_MANUAL, TIME, "earlier");
        waiting("P1", "P1.S2");
        String message = desk.approve("P1.S2");
        assertTrue(message.contains("All Stages of P1 are approved"));
        RunState after = stateStore.load().orElseThrow();
        assertEquals(RunStatus.WAITING_FOR_APPROVAL, after.status());
        assertEquals(null, after.stage());
        assertEquals("P1", after.phase());

        String phaseMessage = desk.approve("P1");
        assertTrue(phaseMessage.contains("Phase P1 approved"));
        assertTrue(approvals.isApproved("P1"));
        assertEquals(RunStatus.IDLE, stateStore.load().orElseThrow().status());
    }

    @Test
    void aPhaseCannotBeApprovedWhileAStageIsStillWaiting() throws IOException {
        waiting("P1", "P1.S1");
        ApprovalException error = assertThrows(ApprovalException.class, () -> desk.approve("P1"));
        assertTrue(error.getMessage().contains("waiting for the decision on P1.S1, not P1"), error.getMessage());
        assertFalse(approvals.isApproved("P1"));
    }

    @Test
    void onlyTheWaitingStageCanBeApproved() throws IOException {
        waiting("P1", "P1.S1");
        assertThrows(ApprovalException.class, () -> desk.approve("P1.S2"));
        assertThrows(ApprovalException.class, () -> desk.approve("P2.S1"));
        assertTrue(approvals.load().isEmpty());
    }

    @Test
    void nothingCanBeApprovedWhenNothingWaits() throws IOException {
        assertThrows(ApprovalException.class, () -> desk.approve("P1.S1")); // no saved state at all
        stateStore.save(new RunState("P1", "P1.S1", 3, RunStatus.STOPPED, Map.of(), TIME));
        ApprovalException error = assertThrows(ApprovalException.class, () -> desk.approve("P1.S1"));
        assertTrue(error.getMessage().contains("the harness is stopped"), error.getMessage());
        stateStore.save(new RunState("P1", "P1.S1", 0, RunStatus.RUNNING, Map.of(), TIME));
        assertThrows(ApprovalException.class, () -> desk.approve("P1.S1"));
        assertTrue(approvals.load().isEmpty());
    }

    @Test
    void aStageCannotBeApprovedTwice() throws IOException {
        waiting("P1", "P1.S1");
        desk.approve("P1.S1");
        waiting("P1", "P1.S1");
        assertThrows(ApprovalException.class, () -> desk.approve("P1.S1"));
    }

    @Test
    void aStageOfAPhaseThePlanDoesNotListLeavesNoPhaseApprovalPending() throws IOException {
        waiting("P9", "P9.S1"); // not in PLAN.md (a toy Stage)
        desk.approve("P9.S1");
        assertEquals(RunStatus.IDLE, stateStore.load().orElseThrow().status());
    }

    // ---- reject ----

    @Test
    void rejectingNeedsANoteRecordsItAndAllowsARerun() throws IOException {
        waiting("P1", "P1.S1");
        assertThrows(ApprovalException.class, () -> desk.reject("P1.S1", " "));
        assertThrows(ApprovalException.class, () -> desk.reject("P1.S1", null));

        String message = desk.reject("P1.S1", "the error message is unclear");
        assertTrue(message.contains("rejected"));
        assertFalse(approvals.isApproved("P1.S1"));
        RunState after = stateStore.load().orElseThrow();
        assertEquals(RunStatus.STOPPED, after.status());
        assertEquals("P1.S1", after.stage());
        assertEquals(0, after.attempt());
        assertTrue(log().contains("Rejected P1.S1. Note: the error message is unclear"));
    }

    @Test
    void aRejectedStageCanBeStartedAgain() throws IOException {
        approvals.approve("P0", ApprovalStore.SOURCE_MANUAL, TIME, "earlier");
        waiting("P1", "P1.S1");
        desk.reject("P1.S1", "again please");
        StartGuard guard = new StartGuard(approvals);
        com.algebra.lusql.harness.contract.StageContract contract = new com.algebra.lusql.harness.contract.StageContract(
                "P1.S1", "g", "a", com.algebra.lusql.harness.contract.ModelTier.MID, java.util.List.of("x"), "i",
                java.util.List.of(), "c", "n", 3, 5);
        guard.check(contract, stateStore.load());
    }

    @Test
    void rejectingSomethingThatIsNotWaitingIsAnError() throws IOException {
        waiting("P1", "P1.S1");
        assertThrows(ApprovalException.class, () -> desk.reject("P1.S2", "x"));
    }

    @Test
    void aWaitingPhaseCanBeRejectedToo() throws IOException {
        waiting("P1", null);
        desk.reject("P1", "the report is missing the test results");
        RunState after = stateStore.load().orElseThrow();
        assertEquals(RunStatus.STOPPED, after.status());
        assertEquals(null, after.stage());
        assertTrue(log().contains("Rejected P1."));
    }

    // ---- test disputes ----

    private void dispute() throws IOException {
        waiting("P1", "P1.S3");
        disputes.save(new DisputeNote("P1.S3", "src/test/TypeTest.java", "wrong expectation", TIME));
    }

    @Test
    void whileADisputeIsOpenNothingCanBeApprovedOrRejected() throws IOException {
        dispute();
        ApprovalException error = assertThrows(ApprovalException.class, () -> desk.approve("P1.S3"));
        assertTrue(error.getMessage().contains("a test dispute is open"), error.getMessage());
        assertThrows(ApprovalException.class, () -> desk.reject("P1.S3", "x"));
    }

    @Test
    void acceptingADisputeRenewsTheLockLogsItAndClearsTheDispute() throws IOException {
        Files.createDirectories(root.resolve("src/test"));
        Files.writeString(root.resolve("src/test/TypeTest.java"), "the fixed test");
        dispute();

        assertThrows(ApprovalException.class, () -> desk.acceptDispute("P1.S3", ""));
        String message = desk.acceptDispute("P1.S3", "test corrected by the human");

        assertTrue(message.contains("lock was renewed"));
        assertTrue(disputes.load().isEmpty());
        RunState after = stateStore.load().orElseThrow();
        assertEquals(RunStatus.STOPPED, after.status());
        assertEquals("P1.S3", after.stage());
        assertEquals(java.util.List.of("src/test/TypeTest.java"), java.util.List.copyOf(after.testFingerprints().keySet()),
                "the lock is taken again from the files as they are now");
        assertTrue(log().contains("Test dispute ACCEPTED for 'src/test/TypeTest.java'"));
        assertTrue(log().contains("test corrected by the human"));
    }

    @Test
    void keepingTheTestLogsItAndLeavesTheLockAsItWas() throws IOException {
        dispute();
        String message = desk.keepTest("P1.S3", "the test is right");
        assertTrue(message.contains("the agent must fix the code"));
        assertTrue(disputes.load().isEmpty());
        RunState after = stateStore.load().orElseThrow();
        assertEquals(RunStatus.STOPPED, after.status());
        assertEquals(Map.of("src/test/A.txt", HASH), after.testFingerprints());
        assertTrue(log().contains("Test dispute REJECTED"));
    }

    @Test
    void aDisputeCanOnlyBeDecidedForItsOwnStageAndOnlyIfOneIsOpen() throws IOException {
        waiting("P1", "P1.S3");
        assertThrows(ApprovalException.class, () -> desk.keepTest("P1.S3", "x")); // none open
        assertThrows(ApprovalException.class, () -> desk.acceptDispute("P1.S3", "x"));
        disputes.save(new DisputeNote("P1.S3", "t", "r", TIME));
        assertThrows(ApprovalException.class, () -> desk.keepTest("P1.S4", "x"));
        assertThrows(ApprovalException.class, () -> desk.acceptDispute("P1.S4", "x"));
        assertTrue(disputes.load().isPresent());
    }

    @Test
    void afterTheDisputeIsDecidedTheStageCanBeApprovedLater() throws IOException {
        dispute();
        desk.keepTest("P1.S3", "keep");
        waiting("P1", "P1.S3");
        assertTrue(desk.approve("P1.S3").contains("approved"));
    }
}
