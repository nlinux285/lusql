package com.algebra.lusql.harness.approval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.harness.gate.DisputeNote;
import com.algebra.lusql.harness.gate.DisputeStore;
import com.algebra.lusql.harness.gate.GateSupport.MutableClock;
import com.algebra.lusql.harness.state.RunState;
import com.algebra.lusql.harness.state.RunStateStore;
import com.algebra.lusql.harness.state.RunStatus;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The human's commands: --approve, --reject, --accept-dispute, --keep-test. The CLI only parses, calls the desk and prints. */
class GateCliTest {

    private static final Instant TIME = Instant.parse("2026-12-30T12:00:00Z");

    @TempDir
    Path root;

    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ByteArrayOutputStream err = new ByteArrayOutputStream();
    MutableClock clock = new MutableClock();

    @BeforeEach
    void setUp() throws IOException {
        Files.writeString(root.resolve("PLAN.md"), "| P1.S1.T1 | a | b | done |\n| P1.S2.T1 | a | b | done |\n");
    }

    private int run(String... args) {
        out.reset();
        err.reset();
        return HarnessCli.run(args, root, new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8), clock);
    }

    private String stdout() {
        return out.toString(StandardCharsets.UTF_8);
    }

    private String stderr() {
        return err.toString(StandardCharsets.UTF_8);
    }

    private void waiting(String stage) throws IOException {
        new RunStateStore(root.resolve("state/run.json"))
                .save(new RunState("P1", stage, 1, RunStatus.WAITING_FOR_APPROVAL, Map.of(), TIME));
    }

    @Test
    void approveWorksEndToEndAndPrintsAPlainSentence() throws IOException {
        waiting("P1.S1");
        assertEquals(0, run("--approve", "P1.S1"));
        assertTrue(stdout().contains("Stage P1.S1 approved"));
        assertEquals("", stderr());
        assertTrue(new ApprovalStore(root.resolve("state/approvals.json")).isApproved("P1.S1"));
        assertTrue(Files.readString(root.resolve("LOG.md")).contains("Approved P1.S1."));
    }

    @Test
    void approveWithNothingWaitingIsRefusedWithExitCodeOne() {
        assertEquals(1, run("--approve", "P1.S1"));
        assertTrue(stderr().startsWith("error: nothing is waiting for approval"), stderr());
        assertEquals("", stdout());
    }

    @Test
    void rejectNeedsANoteAndRecordsIt() throws IOException {
        waiting("P1.S1");
        assertEquals(2, run("--reject", "P1.S1"));
        assertTrue(stderr().contains("--note"));
        assertEquals(2, run("--reject", "P1.S1", "--note"));
        assertEquals(2, run("--reject", "P1.S1", "--why", "x"));
        assertEquals(0, run("--reject", "P1.S1", "--note", "needs a clearer error message"));
        assertTrue(stdout().contains("rejected"));
        assertTrue(Files.readString(root.resolve("LOG.md")).contains("needs a clearer error message"));
    }

    @Test
    void aBlankNoteIsRefusedByTheDeskAndReportedAsAnError() throws IOException {
        waiting("P1.S1");
        assertEquals(1, run("--reject", "P1.S1", "--note", "  "));
        assertTrue(stderr().contains("a note is required"));
    }

    @Test
    void theDisputeCommandsWork() throws IOException {
        waiting("P1.S1");
        new DisputeStore(root.resolve("state/dispute.json")).save(new DisputeNote("P1.S1", "t", "r", TIME));
        assertEquals(1, run("--approve", "P1.S1"));
        assertTrue(stderr().contains("a test dispute is open"));
        assertEquals(0, run("--keep-test", "P1.S1", "--note", "the test is right"));
        assertTrue(stdout().contains("Test kept"));
        assertTrue(new DisputeStore(root.resolve("state/dispute.json")).load().isEmpty());

        waiting("P1.S1");
        new DisputeStore(root.resolve("state/dispute.json")).save(new DisputeNote("P1.S1", "t", "r", TIME));
        assertEquals(0, run("--accept-dispute", "P1.S1", "--note", "fixed the test"));
        assertTrue(stdout().contains("Dispute accepted"));
    }

    @Test
    void stageNeedsExactlyOneIdAndIsNoLongerAPlaceholder() {
        // Replaced in P1.S4 with the human's approval: --stage used to print "not available yet".
        assertEquals(2, run("--stage"));
        assertTrue(stderr().contains("--stage needs exactly one ID"));
        assertEquals(2, run("--stage", "--note"));
        assertEquals(2, run("--stage", "P1.S1", "extra"));
        assertFalse(stderr().contains("not available yet"));
    }

    @Test
    void noArgumentsUnknownCommandsAndMissingIdsShowTheUsage() {
        assertEquals(2, run());
        assertTrue(stderr().contains("Usage:"));
        assertEquals(2, run("--frobnicate", "P1.S1"));
        assertTrue(stderr().contains("unknown command '--frobnicate'"));
        assertEquals(2, run("--approve"));
        assertTrue(stderr().contains("needs an ID"));
        assertEquals(2, run("--approve", "--note", "x"));
        assertEquals(2, run("--approve", "P1.S1", "extra"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"S1", "p1.s1", "P1.S1.T1", "banana"})
    void aBadIdIsAnErrorNotACrash(String id) throws IOException {
        waiting("P1.S1");
        assertEquals(1, run("--approve", id));
        assertFalse(stderr().isBlank());
    }

    @Test
    void aBrokenApprovalsFileIsReportedNotIgnored() throws IOException {
        waiting("P1.S1");
        Files.createDirectories(root.resolve("state"));
        Files.writeString(root.resolve("state/approvals.json"), "not json");
        assertEquals(1, run("--approve", "P1.S1"));
        assertTrue(stderr().contains("approvals.json is not valid JSON"));
    }
}
