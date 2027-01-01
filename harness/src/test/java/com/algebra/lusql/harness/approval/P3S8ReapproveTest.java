package com.algebra.lusql.harness.approval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.harness.gate.DisputeStore;
import com.algebra.lusql.harness.gate.GateSupport.MutableClock;
import com.algebra.lusql.harness.gate.TestLock;
import com.algebra.lusql.harness.log.LogWriter;
import com.algebra.lusql.harness.plan.PlanFile;
import com.algebra.lusql.harness.state.RunState;
import com.algebra.lusql.harness.state.RunStateStore;
import com.algebra.lusql.harness.state.RunStatus;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Tests that a Phase can be approved again through the desk, while a Stage still cannot. */
class P3S8ReapproveTest {

    private static final Instant TIME = Instant.parse("2026-12-30T12:00:00Z");

    @TempDir Path root;

    MutableClock clock = new MutableClock();

    ApprovalStore approvals;
    RunStateStore stateStore;
    DisputeStore disputes;
    ApprovalDesk desk;

    @BeforeEach
    void setUp() throws Exception {
        Path state = root.resolve("state");
        approvals = new ApprovalStore(state.resolve("approvals.json"));
        stateStore = new RunStateStore(state.resolve("run.json"));
        disputes = new DisputeStore(state.resolve("dispute.json"));
        Files.writeString(root.resolve("PLAN.md"),
                "| P1.S1.T1 | a | b | done |\n| P1.S2.T1 | a | b | done |\n", StandardCharsets.UTF_8);
        desk = new ApprovalDesk(root, approvals, stateStore, disputes,
                new LogWriter(root.resolve("LOG.md"), state.resolve("log.checkpoint.json"), clock),
                new PlanFile(root.resolve("PLAN.md")), TestLock.standard(), clock);
    }

    /** Saves a run state that waits for the approval of the given Phase or Stage. */
    private void waiting(String phase, String stage) throws Exception {
        stateStore.save(new RunState(phase, stage, 1, RunStatus.WAITING_FOR_APPROVAL,
                Map.of("src/test/A.txt", "a".repeat(64)), TIME));
    }

    /** Reads the whole log file. */
    private String log() throws Exception {
        return Files.readString(root.resolve("LOG.md"), StandardCharsets.UTF_8);
    }

    @Test
    void aPhaseCanBeApprovedAgain() throws Exception {
        approvals.approve("P1", ApprovalStore.SOURCE_MANUAL, TIME, "first");
        waiting("P1", null);
        String message = desk.approve("P1");
        assertTrue(message.contains("Phase P1 approved"), message);
        ApprovalStore.Approval approval = approvals.load().get("P1");
        assertEquals(ApprovalStore.SOURCE_HARNESS, approval.source());
        assertTrue(approval.note().contains("approved again"), approval.note());
        assertTrue(approval.note().contains("2026-12-30T12:00:00Z"), approval.note());
        assertTrue(log().contains("Approved P1 again (earlier approval at 2026-12-30T12:00:00Z)."), log());
        assertEquals(RunStatus.IDLE, stateStore.load().orElseThrow().status());
    }

    @Test
    void aStageStillCannotBeApprovedTwice() throws Exception {
        approvals.approve("P1.S1", ApprovalStore.SOURCE_MANUAL, TIME, "first");
        waiting("P1", "P1.S1");
        assertThrows(ApprovalException.class, () -> desk.approve("P1.S1"));
        assertEquals("first", approvals.load().get("P1.S1").note());
    }

    @Test
    void theFirstApprovalIsUnchanged() throws Exception {
        waiting("P1", "P1.S1");
        desk.approve("P1.S1");
        assertEquals("approved by the human with --approve", approvals.load().get("P1.S1").note());
        String text = log();
        assertTrue(text.contains("Approved P1.S1."), text);
        assertFalse(text.contains("again"), text);
    }

    @Test
    void rejectThenApproveAgainThroughTheDesk() throws Exception {
        approvals.approve("P1", ApprovalStore.SOURCE_MANUAL, TIME, "first");
        waiting("P1", null);
        desk.reject("P1", "a new Stage was added");
        assertEquals(RunStatus.STOPPED, stateStore.load().orElseThrow().status());
        ApprovalException refused = assertThrows(ApprovalException.class, () -> desk.approve("P1"));
        assertTrue(refused.getMessage().contains("nothing is waiting"), refused.getMessage());
        waiting("P1", null);
        desk.approve("P1");
        assertEquals(ApprovalStore.SOURCE_HARNESS, approvals.load().get("P1").source());
    }

    @Test
    void approvingWhenNothingIsWaitingIsStillRefused() throws Exception {
        approvals.approve("P1", ApprovalStore.SOURCE_MANUAL, TIME, "first");
        stateStore.save(new RunState("P1", null, 0, RunStatus.IDLE, Map.of(), TIME));
        assertThrows(ApprovalException.class, () -> desk.approve("P1"));
        assertEquals("first", approvals.load().get("P1").note());
    }

    @Test
    void theStoreRulesStay() throws Exception {
        approvals.approve("P1", ApprovalStore.SOURCE_MANUAL, TIME, "first");
        ApprovalException twice = assertThrows(ApprovalException.class,
                () -> approvals.approve("P1", ApprovalStore.SOURCE_HARNESS, TIME, "x"));
        assertTrue(twice.getMessage().contains("already approved"), twice.getMessage());
        ApprovalException never = assertThrows(ApprovalException.class,
                () -> approvals.approveAgain("P2", ApprovalStore.SOURCE_HARNESS, TIME, "x"));
        assertTrue(never.getMessage().contains("has not been approved before"), never.getMessage());
    }

    @Test
    void theOrderIsKept() throws Exception {
        approvals.approve("P0", ApprovalStore.SOURCE_MANUAL, TIME, "first");
        approvals.approve("P1", ApprovalStore.SOURCE_MANUAL, TIME, "first");
        approvals.approveAgain("P0", ApprovalStore.SOURCE_HARNESS, TIME, "again");
        assertEquals(List.of("P0", "P1"), new ArrayList<>(approvals.load().keySet()));
    }
}
