package com.algebra.lusql.harness.gate;

import static com.algebra.lusql.harness.gate.GateSupport.ALL;
import static com.algebra.lusql.harness.gate.GateSupport.COMPILE;
import static com.algebra.lusql.harness.gate.GateSupport.STAGE;
import static com.algebra.lusql.harness.gate.GateSupport.dispute;
import static com.algebra.lusql.harness.gate.GateSupport.done;
import static com.algebra.lusql.harness.gate.GateSupport.read;
import static com.algebra.lusql.harness.gate.GateSupport.runTest;
import static com.algebra.lusql.harness.gate.GateSupport.write;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.harness.agents.FakeModel;
import com.algebra.lusql.harness.gate.GateSupport.MutableClock;
import com.algebra.lusql.harness.gate.GateSupport.Shell;
import com.algebra.lusql.harness.log.LogWriter;
import com.algebra.lusql.harness.runtime.LoopLimits;
import com.algebra.lusql.harness.state.RunState;
import com.algebra.lusql.harness.state.RunStateStore;
import com.algebra.lusql.harness.state.RunStatus;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * P1.S3.T2: the bounded fix. A fake model and a scripted shell drive the real controller code on a
 * real temporary project folder: write phase, test lock, gate, at most 3 different fix attempts.
 */
class GateBoundedFixTest {

    static final String TEST_FILE = "src/test/ATest.txt";

    @TempDir
    Path root;

    MutableClock clock = new MutableClock();
    Shell shell = new Shell();
    FakeModel model = new FakeModel();
    RunStateStore stateStore;
    DisputeStore disputes;
    LoopLimits limits = new LoopLimits(10, Duration.ofMinutes(25), 1_000_000, 2, Duration.ofMinutes(1));

    @BeforeEach
    void setUp() {
        stateStore = new RunStateStore(root.resolve("state/run.json"));
        disputes = new DisputeStore(root.resolve("state/dispute.json"));
    }

    private StageResult run() throws IOException {
        return run(GateSupport.contract());
    }

    private StageResult run(com.algebra.lusql.harness.contract.StageContract contract) throws IOException {
        LogWriter log = new LogWriter(root.resolve("LOG.md"), root.resolve("state/log.checkpoint.json"), clock);
        return new BoundedFix(root, model, shell, new GateCommands(COMPILE, ALL), TestLock.standard(), stateStore, log,
                disputes, clock).run(contract, limits);
    }

    /** A write phase that writes one code file and one test file and says done (3 model calls). */
    private FakeModel withWritePhase() {
        return model.reply(write("src/main/A.txt", "v1")).reply(write(TEST_FILE, "test text")).reply(done());
    }

    private String logText() throws IOException {
        return Files.readString(root.resolve("LOG.md"), StandardCharsets.UTF_8);
    }

    private RunState state() throws IOException {
        return stateStore.load().orElseThrow();
    }

    // ---- green gate on the first run ----

    @Test
    void aStageThatIsGreenAtOnceUsesNoAttemptAndWaitsForApproval() throws IOException {
        withWritePhase();
        StageResult result = run();

        assertEquals(StageOutcome.GREEN, result.outcome());
        assertTrue(result.outcome().isGreen());
        assertEquals(0, result.attemptsUsed());
        assertEquals(3, model.callCount(), "the write phase is 3 model calls and is not an attempt");
        assertEquals(List.of(COMPILE, STAGE, ALL), shell.commands);
        assertEquals(RunStatus.WAITING_FOR_APPROVAL, state().status());
        assertEquals("P9.S1", state().stage());
        assertEquals(0, state().attempt());
        assertTrue(logText().contains("Gated run finished GREEN"));
        assertTrue(logText().contains("NOT approved yet"));
    }

    @Test
    void theTestsWrittenInTheWritePhaseAreLockedAfterIt() throws IOException {
        withWritePhase();
        run();
        assertEquals(List.of(TEST_FILE), List.copyOf(state().testFingerprints().keySet()));
        assertTrue(state().testFingerprints().get(TEST_FILE).matches("[0-9a-f]{64}"));
    }

    // ---- fix attempts ----

    @Test
    void aRedStageIsFixedInTheFirstAttempt() throws IOException {
        shell.failOnce(STAGE, "expected 5 but was 4");
        withWritePhase().reply(write("src/main/A.txt", "v2")).reply(done());
        StageResult result = run();

        assertEquals(StageOutcome.GREEN, result.outcome());
        assertEquals(1, result.attemptsUsed());
        assertEquals(1, result.attempts().size());
        assertEquals(RunStatus.WAITING_FOR_APPROVAL, state().status());
        assertEquals(1, state().attempt());
        String firstFixPrompt = model.prompts().get(3);
        assertTrue(firstFixPrompt.contains("FIX ATTEMPT 1 of 3"));
        assertTrue(firstFixPrompt.contains("red at 'stage test'"));
        assertTrue(firstFixPrompt.contains("expected 5 but was 4"));
        assertTrue(firstFixPrompt.contains("LOCKED"));
    }

    @Test
    void aStageThatIsAlwaysRedStopsAfterExactlyThreeAttemptsAndIsNotDone() throws IOException {
        shell.failAlways(STAGE, "still red");
        withWritePhase()
                .reply(write("src/main/A.txt", "v2")).reply(done())
                .reply(write("src/main/A.txt", "v3")).reply(done())
                .reply(write("src/main/A.txt", "v4")).reply(done());
        StageResult result = run();

        assertEquals(StageOutcome.STOPPED_ATTEMPTS_USED, result.outcome());
        assertFalse(result.outcome().isGreen());
        assertEquals(3, result.attemptsUsed());
        assertEquals(3, result.attempts().size());
        assertEquals(9, model.callCount(), "3 write-phase calls plus 3 attempts of 2 calls: no fourth attempt");
        assertEquals(4, shell.count(COMPILE), "the first gate run plus one per attempt");
        assertEquals(RunStatus.STOPPED, state().status());
        assertEquals(3, state().attempt());
        String log = logText();
        assertTrue(log.contains("STOPPED (STOPPED_ATTEMPTS_USED)"));
        assertTrue(log.contains("Attempt 3:"));
        assertTrue(log.contains("The Stage is NOT done"));
        assertTrue(result.message().contains("3 different fix attempts"));
    }

    @Test
    void theSameFixTwiceIsRejectedAsNotDifferentAndTheGateIsNotRun() throws IOException {
        shell.failAlways(STAGE, "still red");
        withWritePhase()
                .reply(write("src/main/A.txt", "v2")).reply(done())
                .reply(write("src/main/A.txt", "v2")).reply(done()) // word for word the same as attempt 1
                .reply(write("src/main/A.txt", "v3")).reply(done());
        StageResult result = run();

        assertEquals(StageOutcome.STOPPED_ATTEMPTS_USED, result.outcome());
        assertEquals(3, result.attemptsUsed(), "a rejected attempt still counts");
        assertTrue(result.attempts().get(1).verdict().contains("not different"));
        assertEquals(3, shell.count(COMPILE), "gate runs: first run, attempt 1 and attempt 3 (attempt 2 was rejected)");
    }

    @Test
    void anAttemptThatChangesNothingIsRejectedToo() throws IOException {
        shell.failAlways(STAGE, "still red");
        withWritePhase().reply(read("src/main/A.txt")).reply(done())
                .reply(done()).reply(done()).reply(done());
        StageResult result = run();
        assertEquals(StageOutcome.STOPPED_ATTEMPTS_USED, result.outcome());
        assertTrue(result.attempts().stream().allMatch(a -> a.verdict().contains("not different")));
        assertEquals(1, shell.count(COMPILE), "no attempt changed anything, so the gate only ran once");
    }

    @Test
    void goingBackToAnEarlierStateOfTheCodeIsRejected() throws IOException {
        shell.failAlways(STAGE, "still red");
        withWritePhase()
                .reply(write("src/main/A.txt", "v2")).reply(done())
                .reply(write("src/main/A.txt", "v1")).reply(done()) // back to the state after the write phase
                .reply(write("src/main/A.txt", "v3")).reply(done());
        StageResult result = run();
        assertTrue(result.attempts().get(1).verdict().contains("not different"));
    }

    @Test
    void theAttemptLimitFromTheStageFormIsUsed() throws IOException {
        shell.failAlways(STAGE, "still red");
        withWritePhase().reply(write("src/main/A.txt", "v2")).reply(done());
        StageResult result = run(GateSupport.contract(1, 25));
        assertEquals(StageOutcome.STOPPED_ATTEMPTS_USED, result.outcome());
        assertEquals(1, result.attemptsUsed());
    }

    @Test
    void aFixLoopThatRunsOutOfRoundsStillGetsItsChangedCodeChecked() throws IOException {
        limits = new LoopLimits(2, Duration.ofMinutes(25), 1_000_000, 2, Duration.ofMinutes(1));
        shell.failOnce(STAGE, "red");
        model.reply(write("src/main/A.txt", "v1")).reply(done())
                .reply(write("src/main/A.txt", "v2")).reply(read("src/main/A.txt")); // no "done" within 2 rounds
        StageResult result = run();
        assertEquals(StageOutcome.GREEN, result.outcome());
        assertEquals(1, result.attemptsUsed());
    }

    @Test
    void theFailureOfEarlierAttemptsIsShownToTheNextAttempt() throws IOException {
        shell.failAlways(STAGE, "still red");
        withWritePhase()
                .reply(write("src/main/A.txt", "v2")).reply(done())
                .reply(write("src/main/A.txt", "v3")).reply(done())
                .reply(write("src/main/A.txt", "v4")).reply(done());
        run();
        String attemptTwoPrompt = model.prompts().get(5);
        assertTrue(attemptTwoPrompt.contains("FIX ATTEMPT 2 of 3"));
        assertTrue(attemptTwoPrompt.contains("Attempt 1 result:"));
    }

    // ---- the test lock during attempts ----

    @Test
    void editingALockedTestStopsTheRunAtOnceAndIsNotCountedAsAnAttempt() throws IOException {
        shell.failAlways(STAGE, "red");
        withWritePhase().reply(write(TEST_FILE, "expects 4 now")).reply(runTest()).reply(done());
        StageResult result = run();

        assertEquals(StageOutcome.STOPPED_TEST_LOCK, result.outcome());
        assertEquals(0, result.attemptsUsed());
        assertTrue(result.message().contains(TEST_FILE));
        assertEquals(2, shell.commands.size(), "only the first gate run (compile, stage test); the edited test was never run");
        assertEquals(RunStatus.STOPPED, state().status());
        assertTrue(logText().contains("STOPPED_TEST_LOCK"));
    }

    @Test
    void editingALockedTestAndThenJustSayingDoneIsCaughtToo() throws IOException {
        shell.failAlways(STAGE, "red");
        withWritePhase().reply(write(TEST_FILE, "weaker test")).reply(done());
        StageResult result = run();
        assertEquals(StageOutcome.STOPPED_TEST_LOCK, result.outcome());
        assertEquals(0, result.attemptsUsed());
    }

    @ParameterizedTest
    @ValueSource(strings = {"@Disabled test text", "", "test text and one more line"})
    void disablingOrWeakeningALockedTestIsCaught(String newContent) throws IOException {
        shell.failAlways(STAGE, "red");
        withWritePhase().reply(write(TEST_FILE, newContent)).reply(done());
        assertEquals(StageOutcome.STOPPED_TEST_LOCK, run().outcome());
    }

    @Test
    void deletingALockedTestIsCaughtAndNotCounted() throws IOException {
        shell.failAlways(STAGE, "red");
        int[] calls = {0};
        model.beforeEachCall(() -> {
            if (++calls[0] == 4) { // the first call of the first fix attempt
                try {
                    Files.delete(root.resolve(TEST_FILE));
                } catch (IOException e) {
                    throw new AssertionError(e);
                }
            }
        });
        withWritePhase().reply(write("src/main/A.txt", "v2")).reply(done());
        StageResult result = run();
        assertEquals(StageOutcome.STOPPED_TEST_LOCK, result.outcome());
        assertEquals(0, result.attemptsUsed());
        assertTrue(result.message().contains("deleted") || result.message().contains(TEST_FILE));
    }

    @Test
    void aBuildScriptThatCouldSkipTestsIsLockedToo() throws IOException {
        shell.failAlways(STAGE, "red");
        model.reply(write("build.gradle", "plugins { id 'java' }")).reply(done())
                .reply(write("build.gradle", "test { enabled = false }")).reply(done());
        StageResult result = run();
        assertEquals(StageOutcome.STOPPED_TEST_LOCK, result.outcome());
        assertTrue(result.message().contains("build.gradle"));
    }

    @Test
    void anAddedTestFileIsAllowedAndGetsLocked() throws IOException {
        shell.failOnce(STAGE, "red");
        withWritePhase().reply(write("src/test/BTest.txt", "extra test")).reply(write("src/main/A.txt", "v2"))
                .reply(runTest()).reply(done());
        StageResult result = run();

        assertEquals(StageOutcome.GREEN, result.outcome());
        assertEquals(1, result.attemptsUsed());
        assertTrue(state().testFingerprints().containsKey("src/test/BTest.txt"), "the new test is locked from now on");
        assertTrue(state().testFingerprints().containsKey(TEST_FILE));
    }

    @Test
    void anAddedTestThatIsEditedLaterIsCaught() throws IOException {
        shell.failAlways(STAGE, "red");
        withWritePhase()
                .reply(write("src/test/BTest.txt", "extra test")).reply(write("src/main/A.txt", "v2")).reply(done())
                .reply(write("src/test/BTest.txt", "extra test, weakened")).reply(done());
        StageResult result = run();
        assertEquals(StageOutcome.STOPPED_TEST_LOCK, result.outcome());
        assertEquals(1, result.attemptsUsed(), "attempt 1 counted; the violation in attempt 2 is not");
        assertTrue(result.message().contains("src/test/BTest.txt"));
    }

    // ---- test dispute ----

    @Test
    void aDisputeStopsTheRunAndWritesANoteWithoutUsingAnAttempt() throws IOException {
        shell.failAlways(STAGE, "red");
        withWritePhase().reply(dispute(TEST_FILE, "it expects null to be accepted, but the interface forbids null"));
        StageResult result = run();

        assertEquals(StageOutcome.STOPPED_DISPUTE, result.outcome());
        assertEquals(0, result.attemptsUsed());
        DisputeNote note = result.dispute();
        assertNotNull(note);
        assertEquals("P9.S1", note.stage());
        assertEquals(TEST_FILE, note.test());
        assertEquals(note, disputes.load().orElseThrow());
        assertEquals(RunStatus.WAITING_FOR_APPROVAL, state().status());
        assertTrue(logText().contains("--accept-dispute"));
        assertEquals("test text", Files.readString(root.resolve(TEST_FILE)), "the locked test must stay unchanged");
    }

    @Test
    void aDisputeInTheWritePhaseIsHandledTheSameWay() throws IOException {
        model.reply(dispute("src/test/OldTest.txt", "conflicts with the new interface"));
        StageResult result = run();
        assertEquals(StageOutcome.STOPPED_DISPUTE, result.outcome());
        assertEquals("src/test/OldTest.txt", disputes.load().orElseThrow().test());
        assertTrue(shell.commands.isEmpty());
    }

    // ---- other ways to stop ----

    @Test
    void aWritePhaseThatDoesNotFinishStopsTheStageBeforeAnyLock() throws IOException {
        model.reply("banana");
        StageResult result = run();
        assertEquals(StageOutcome.STOPPED_WRITE_PHASE, result.outcome());
        assertTrue(shell.commands.isEmpty());
        assertTrue(state().testFingerprints().isEmpty());
        assertEquals(RunStatus.STOPPED, state().status());
        assertNull(result.dispute());
    }

    @Test
    void aModelFailureDuringAFixAttemptStopsTheStageWithoutCountingAnAttempt() throws IOException {
        shell.failAlways(STAGE, "red");
        withWritePhase().failFatal("not logged in");
        StageResult result = run();
        assertEquals(StageOutcome.STOPPED_MODEL_FAILURE, result.outcome());
        assertEquals(0, result.attemptsUsed());
        assertTrue(result.message().contains("not logged in"));
    }

    @Test
    void theStageTimeLimitCountsFromTheStartOfTheWritePhaseAndEndsTheStage() throws IOException {
        shell.failAlways(STAGE, "red");
        model.beforeEachCall(() -> clock.advance(Duration.ofMinutes(12)));
        withWritePhase().reply(write("src/main/A.txt", "v2")).reply(done());
        StageResult result = run(); // 25 minutes allowed; the write phase alone takes 36
        assertEquals(StageOutcome.STOPPED_TIME, result.outcome());
        assertEquals(0, result.attemptsUsed());
        assertTrue(result.elapsed().toMinutes() >= 25);
        assertEquals(RunStatus.STOPPED, state().status());
    }

    @Test
    void timeThatRunsOutDuringAnAttemptEndsTheStageBeforeTheGateRuns() throws IOException {
        shell.failAlways(STAGE, "red");
        int[] calls = {0};
        model.beforeEachCall(() -> {
            if (++calls[0] == 4) {
                clock.advance(Duration.ofMinutes(30));
            }
        });
        withWritePhase().reply(write("src/main/A.txt", "v2")).reply(done());
        StageResult result = run();
        assertEquals(StageOutcome.STOPPED_TIME, result.outcome());
        assertEquals(1, result.attemptsUsed());
        assertEquals(1, shell.count(COMPILE), "the gate was not run again after the time ran out");
    }

    @Test
    void theLoopTimeInsideAnAttemptIsShortenedToWhatIsLeftOfTheStageBudget() throws IOException {
        shell.failAlways(STAGE, "red");
        // The write phase uses 20 of the 25 minutes. The attempt's loop may only use the remaining 5.
        int[] calls = {0};
        model.beforeEachCall(() -> {
            calls[0]++;
            if (calls[0] == 3) {
                clock.advance(Duration.ofMinutes(20));
            } else if (calls[0] > 3) {
                clock.advance(Duration.ofMinutes(3));
            }
        });
        withWritePhase().thenRepeat(read("src/main/A.txt"));
        StageResult result = run();
        assertEquals(StageOutcome.STOPPED_TIME, result.outcome());
        assertTrue(model.callCount() <= 3 + 3, "the fix loop must stop at the stage budget, not run its own 25 minutes");
    }

    @Test
    void everyRunWritesALogEntryAndSavesTheState() throws IOException {
        shell.failAlways(STAGE, "red");
        withWritePhase().reply(dispute(TEST_FILE, "wrong"));
        run();
        assertTrue(logText().contains("| P9.S1 | toy-agent / mid"));
        assertEquals(RunStatus.WAITING_FOR_APPROVAL, state().status());
    }
}
