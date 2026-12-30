package com.algebra.lusql.harness.approval;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.harness.contract.ModelTier;
import com.algebra.lusql.harness.contract.StageContract;
import com.algebra.lusql.harness.state.RunState;
import com.algebra.lusql.harness.state.RunStatus;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** P1.S3.T3: Phase N+1 is refused until Phase N is approved, plus the approvals file. */
class GatePhaseOrderTest {

    private static final Instant TIME = Instant.parse("2026-12-30T12:00:00Z");

    @TempDir
    Path dir;

    ApprovalStore approvals;
    StartGuard guard;

    @BeforeEach
    void setUp() {
        approvals = new ApprovalStore(dir.resolve("state/approvals.json"));
        guard = new StartGuard(approvals);
    }

    private static StageContract stage(String id, List<String> dependsOn) {
        return new StageContract(id, "goal", "agent", ModelTier.MID, List.of("x.txt"), "i", dependsOn, "cmd", "none", 3, 10);
    }

    private void approve(String... ids) throws IOException {
        for (String id : ids) {
            approvals.approve(id, ApprovalStore.SOURCE_HARNESS, TIME, "test");
        }
    }

    private static Optional<RunState> state(RunStatus status) {
        return Optional.of(new RunState("P1", "P1.S2", 0, status, Map.of(), TIME));
    }

    // ---- the rule: Phase N+1 only after Phase N is approved ----

    @Test
    void aStageOfTheNextPhaseIsRefusedUntilThePreviousPhaseIsApproved() throws IOException {
        approve("P1.S1", "P1.S2");
        StartRefusedException error = assertThrows(StartRefusedException.class,
                () -> guard.check(stage("P2.S1", List.of()), Optional.empty()));
        assertTrue(error.getMessage().contains("Phase P1 has not been approved yet"), error.getMessage());
    }

    @Test
    void approvingTheStagesIsNotEnoughThePhaseItselfMustBeApproved() throws IOException {
        approve("P0.S1", "P0.S2", "P0.S3", "P1.S1");
        assertThrows(StartRefusedException.class, () -> guard.check(stage("P2.S1", List.of("P1.S1")), Optional.empty()));
    }

    @Test
    void onceThePreviousPhaseIsApprovedTheNextPhaseMayStart() throws IOException {
        approve("P1");
        assertDoesNotThrow(() -> guard.check(stage("P2.S1", List.of()), Optional.empty()));
    }

    @Test
    void phaseZeroNeedsNoEarlierPhase() {
        assertDoesNotThrow(() -> guard.check(stage("P0.S1", List.of()), Optional.empty()));
    }

    @Test
    void phaseTenNeedsPhaseNineNotPhaseOne() throws IOException {
        approve("P1");
        assertThrows(StartRefusedException.class, () -> guard.check(stage("P10.S1", List.of()), Optional.empty()));
        approve("P9");
        assertDoesNotThrow(() -> guard.check(stage("P10.S1", List.of()), Optional.empty()));
    }

    // ---- the other rules of the guard ----

    @Test
    void everyStageTheFormDependsOnMustBeApproved() throws IOException {
        approve("P1");
        StartRefusedException error = assertThrows(StartRefusedException.class,
                () -> guard.check(stage("P2.S2", List.of("P2.S1")), Optional.empty()));
        assertTrue(error.getMessage().contains("depends on P2.S1"), error.getMessage());
        approve("P2.S1");
        assertDoesNotThrow(() -> guard.check(stage("P2.S2", List.of("P2.S1")), Optional.empty()));
    }

    @Test
    void nothingStartsWhileSomethingWaitsForTheHuman() throws IOException {
        approve("P0");
        StartRefusedException error = assertThrows(StartRefusedException.class,
                () -> guard.check(stage("P1.S3", List.of()), state(RunStatus.WAITING_FOR_APPROVAL)));
        assertTrue(error.getMessage().contains("Stage P1.S2 is waiting for your decision"), error.getMessage());
    }

    @Test
    void aWaitingPhaseBlocksStartsToo() throws IOException {
        approve("P0");
        Optional<RunState> waitingPhase = Optional.of(new RunState("P1", null, 0, RunStatus.WAITING_FOR_APPROVAL, Map.of(), TIME));
        StartRefusedException error = assertThrows(StartRefusedException.class,
                () -> guard.check(stage("P1.S3", List.of()), waitingPhase));
        assertTrue(error.getMessage().contains("Phase P1 is waiting"), error.getMessage());
    }

    @Test
    void otherStatesDoNotBlockAStart() throws IOException {
        approve("P0");
        for (RunStatus status : List.of(RunStatus.IDLE, RunStatus.STOPPED, RunStatus.DONE, RunStatus.RUNNING)) {
            assertDoesNotThrow(() -> guard.check(stage("P1.S3", List.of()), state(status)), status.toString());
        }
    }

    @Test
    void aStageThatIsAlreadyApprovedIsNotRunAgain() throws IOException {
        approve("P0", "P1.S1");
        StartRefusedException error = assertThrows(StartRefusedException.class,
                () -> guard.check(stage("P1.S1", List.of()), Optional.empty()));
        assertTrue(error.getMessage().contains("already approved"), error.getMessage());
    }

    // ---- the approvals file ----

    @Test
    void approvalsSurviveSavingAndLoadingInOrder() throws IOException {
        approve("P1.S1", "P1.S2", "P1");
        Map<String, ApprovalStore.Approval> loaded = approvals.load();
        assertEquals(List.of("P1.S1", "P1.S2", "P1"), List.copyOf(loaded.keySet()));
        assertEquals(ApprovalStore.SOURCE_HARNESS, loaded.get("P1").source());
        assertEquals(TIME, loaded.get("P1").recordedAt());
        assertTrue(approvals.isApproved("P1.S1"));
        assertTrue(!approvals.isApproved("P9"));
    }

    @Test
    void noFileMeansNothingIsApproved() throws IOException {
        assertTrue(approvals.load().isEmpty());
    }

    @Test
    void approvingTwiceOrWithABadIdIsAnError() throws IOException {
        approve("P1.S1");
        assertThrows(ApprovalException.class, () -> approve("P1.S1"));
        for (String bad : List.of("", "S1", "p1.s1", "P1.S1.T1", "P1.", "phase 1")) {
            assertThrows(ApprovalException.class, () -> approvals.approve(bad, "harness", TIME, "x"), bad);
        }
    }

    private static final String VALID = """
            {"version": 1, "approved": [
              {"id": "P1", "source": "harness", "recordedAt": "2026-12-30T12:00:00Z", "note": "n"}]}
            """;

    @ParameterizedTest
    @ValueSource(strings = {"", "not json", "[]", "{}", "{\"version\": 2, \"approved\": []}", "{\"version\": 1}",
            "{\"version\": 1, \"approved\": {}}", "{\"version\": 1, \"approved\": [5]}",
            "{\"version\": 1, \"approved\": [], \"extra\": 1}",
            "{\"version\": 1, \"approved\": [{\"id\": \"P1\", \"source\": \"h\"}]}",
            "{\"version\": 1, \"approved\": [{\"id\": \"bad\", \"source\": \"h\", \"recordedAt\": \"2026-12-30T12:00:00Z\", \"note\": \"n\"}]}",
            "{\"version\": 1, \"approved\": [{\"id\": \"P1\", \"source\": \"h\", \"recordedAt\": \"soon\", \"note\": \"n\"}]}",
            "{\"version\": 1, \"approved\": [{\"id\": \"P1\", \"source\": \" \", \"recordedAt\": \"2026-12-30T12:00:00Z\", \"note\": \"n\"}]}"})
    void aBrokenApprovalsFileIsRejectedNotGuessedAt(String text) throws IOException {
        Path file = dir.resolve("state/approvals.json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, text, StandardCharsets.UTF_8);
        assertThrows(ApprovalException.class, () -> new ApprovalStore(file).load());
    }

    @Test
    void aValidFileAndADuplicateEntry() throws IOException {
        Path file = dir.resolve("state/approvals.json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, VALID, StandardCharsets.UTF_8);
        assertTrue(new ApprovalStore(file).isApproved("P1"));
        String twice = VALID.replace("}]}", "}, {\"id\": \"P1\", \"source\": \"harness\", \"recordedAt\": \"2026-12-30T12:00:00Z\", \"note\": \"n\"}]}");
        Files.writeString(file, twice, StandardCharsets.UTF_8);
        assertThrows(ApprovalException.class, () -> new ApprovalStore(file).load());
    }

    @Test
    void theRealApprovalsFileOfTheProjectIsValidAndRecordsThePastApprovals() throws IOException {
        ApprovalStore real = new ApprovalStore(Path.of("..", "state", "approvals.json"));
        Map<String, ApprovalStore.Approval> loaded = real.load();
        for (String id : List.of("P0.S1", "P0.S2", "P0.S3", "P0", "P1.S1", "P1.S2")) {
            assertTrue(loaded.containsKey(id), id + " should be recorded as approved");
            assertEquals(ApprovalStore.SOURCE_MANUAL, loaded.get(id).source());
        }
        // The rule works on the real record, with Stage IDs that never exist in the plan so this test
        // does not change when the human approves further Stages: Phase 0 is approved, Phase 98 is not.
        StartGuard realGuard = new StartGuard(real);
        assertDoesNotThrow(() -> realGuard.check(stage("P1.S99", List.of("P0.S3")), Optional.empty()));
        assertThrows(StartRefusedException.class, () -> realGuard.check(stage("P99.S1", List.of()), Optional.empty()));
    }
}
