package com.algebra.lusql.harness.runtime;

import static com.algebra.lusql.harness.runtime.RuntimeSupport.doneAction;
import static com.algebra.lusql.harness.runtime.RuntimeSupport.limits;
import static com.algebra.lusql.harness.runtime.RuntimeSupport.readAction;
import static com.algebra.lusql.harness.runtime.RuntimeSupport.runTestAction;
import static com.algebra.lusql.harness.runtime.RuntimeSupport.writeAction;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.harness.agents.FakeModel;
import com.algebra.lusql.harness.contract.ModelTier;
import com.algebra.lusql.harness.contract.StageContract;
import com.algebra.lusql.harness.runtime.RuntimeSupport.MutableClock;
import com.algebra.lusql.harness.runtime.RuntimeSupport.ScriptedTests;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** P1.S2.T2 to T4: the loop and its limits, failure classes, stop conditions and final-state check. */
class RuntimeAgentLoopTest {

    @TempDir
    Path root;

    StageContract contract = RuntimeSupport.contract();
    MutableClock clock = new MutableClock();
    ProjectFiles files;

    @BeforeEach
    void setUp() throws IOException {
        files = new ProjectFiles(root, contract.allowedFiles());
    }

    private LoopResult run(FakeModel model, ScriptedTests tests, LoopLimits limits) {
        AgentLoop loop = new AgentLoop(model, files, tests,
                new StandardFinalCheck(files, tests, contract.testCommand(), Duration.ofMinutes(1)), clock);
        return loop.run(contract, limits);
    }

    // ---- the happy path: a toy Stage with the fake model ----

    @Test
    void aToyStageIsCompletedWithTheFakeModel() throws IOException {
        Files.writeString(root.resolve("notes.txt"), "some notes");
        FakeModel model = new FakeModel()
                .reply(readAction("notes.txt"))
                .reply(writeAction("hello.txt", "hi"))
                .reply(runTestAction())
                .reply(doneAction("created hello.txt"));
        ScriptedTests tests = ScriptedTests.passing();

        LoopResult result = run(model, tests, limits(20));

        assertEquals(RunOutcome.COMPLETED, result.outcome());
        assertTrue(result.outcome().isSuccess());
        assertEquals(4, result.rounds());
        assertEquals("hi", Files.readString(root.resolve("hello.txt"), StandardCharsets.UTF_8));
        assertEquals(Set.of("hello.txt"), result.filesWritten());
        assertEquals(List.of(RuntimeSupport.TEST_COMMAND, RuntimeSupport.TEST_COMMAND), tests.commands,
                "one run_test by the model and one final check by the controller");
        assertTrue(result.message().contains("created hello.txt"));
        assertEquals("some notes", result.steps().get(0).observation());
        assertTrue(result.steps().get(1).observation().startsWith("wrote 2 characters"));
        assertTrue(result.steps().get(2).observation().startsWith("test PASSED"));
        assertTrue(result.steps().get(3).observation().contains("controller check passed"));
        assertTrue(result.totalTokens() > 0);
    }

    @Test
    void theStageTierIsPassedToTheModelInEveryCall() {
        contract = RuntimeSupport.contract(ModelTier.LIGHT, List.of("hello.txt"));
        FakeModel model = new FakeModel().reply(readAction("x")).reply(doneAction("ok"));
        run(model, ScriptedTests.passing(), limits(5));
        assertEquals(List.of(ModelTier.LIGHT, ModelTier.LIGHT), model.tiers());
    }

    @Test
    void doneInTheVeryFirstRoundWithNothingWrittenIsAccepted() {
        LoopResult result = run(new FakeModel().reply(doneAction("nothing to do")), ScriptedTests.passing(), limits(5));
        assertEquals(RunOutcome.COMPLETED, result.outcome());
        assertEquals(1, result.rounds());
        assertTrue(result.filesWritten().isEmpty());
    }

    @Test
    void doneOnTheLastAllowedRoundStillCounts() {
        FakeModel model = new FakeModel().reply(readAction("a")).reply(readAction("b")).reply(doneAction("ok"));
        LoopResult result = run(model, ScriptedTests.passing(), limits(3));
        assertEquals(RunOutcome.COMPLETED, result.outcome());
        assertEquals(3, model.callCount());
    }

    @Test
    void aFencedAnswerIsAccepted() {
        FakeModel model = new FakeModel().reply("```json\n" + doneAction("ok") + "\n```");
        assertEquals(RunOutcome.COMPLETED, run(model, ScriptedTests.passing(), limits(3)).outcome());
    }

    // ---- limit: rounds ----

    @Test
    void aModelThatNeverSaysDoneIsStoppedAtTheRoundLimit() {
        FakeModel model = new FakeModel().thenRepeat(readAction("notes.txt"));
        LoopResult result = run(model, ScriptedTests.passing(), limits(20));
        assertEquals(RunOutcome.STOPPED_MAX_ROUNDS, result.outcome());
        assertFalse(result.outcome().isSuccess());
        assertEquals(20, model.callCount());
        assertEquals(20, result.rounds());
        assertTrue(result.message().contains("20 rounds"));
    }

    // ---- limit: time ----

    @Test
    void theTimeLimitStopsTheLoop() {
        FakeModel model = new FakeModel().thenRepeat(readAction("notes.txt"))
                .beforeEachCall(() -> clock.advance(Duration.ofMinutes(10)));
        LoopResult result = run(model, ScriptedTests.passing(), limits(20)); // 25 minutes allowed
        assertEquals(RunOutcome.STOPPED_MAX_TIME, result.outcome());
        assertEquals(3, model.callCount());
        assertEquals(Duration.ofMinutes(30), result.elapsed());
        assertTrue(result.message().contains("25 minutes"));
    }

    @Test
    void theTimeLimitAlsoCountsWhileRetrying() {
        FakeModel model = new FakeModel().failRetriable("busy").failRetriable("busy").failRetriable("busy")
                .beforeEachCall(() -> clock.advance(Duration.ofMinutes(3)));
        LoopLimits tight = new LoopLimits(5, Duration.ofMinutes(5), 1_000_000, 5, Duration.ofMinutes(1));
        LoopResult result = run(model, ScriptedTests.passing(), tight);
        assertEquals(RunOutcome.STOPPED_MAX_TIME, result.outcome());
        assertEquals(2, model.callCount());
    }

    // ---- limit: tokens ----

    @Test
    void theTokenLimitStopsTheLoopAfterTheRoundThatCrossedIt() {
        FakeModel model = new FakeModel().reply(readAction("a"), 100, 500).reply(readAction("a"), 100, 500)
                .reply(readAction("a"), 100, 500);
        LoopLimits small = new LoopLimits(20, Duration.ofMinutes(25), 1_000, 2, Duration.ofMinutes(1));
        LoopResult result = run(model, ScriptedTests.passing(), small);
        assertEquals(RunOutcome.STOPPED_MAX_TOKENS, result.outcome());
        assertEquals(2, model.callCount());
        assertEquals(1_200, result.totalTokens());
    }

    @Test
    void tokensAreAddedUpOverAllRounds() {
        FakeModel model = new FakeModel().reply(readAction("a"), 10, 5).reply(doneAction("ok"), 20, 7);
        LoopResult result = run(model, ScriptedTests.passing(), limits(5));
        assertEquals(42, result.totalTokens());
        assertEquals(15, result.steps().get(0).tokens());
        assertEquals(27, result.steps().get(1).tokens());
    }

    // ---- failure classes ----

    @Test
    void aTemporaryFailureIsRetriedAndThenSucceeds() {
        FakeModel model = new FakeModel().failRetriable("timeout").failRetriable("timeout").reply(doneAction("ok"));
        LoopResult result = run(model, ScriptedTests.passing(), limits(5)); // retry limit is 2
        assertEquals(RunOutcome.COMPLETED, result.outcome());
        assertEquals(3, model.callCount());
        assertEquals(2, result.steps().get(0).retries());
        assertEquals(1, result.rounds(), "retries do not use up rounds");
    }

    @Test
    void aTemporaryFailureThatKeepsHappeningStopsAtTheRetryLimit() {
        FakeModel model = new FakeModel().failRetriable("timeout").failRetriable("timeout").failRetriable("timeout")
                .reply(doneAction("never reached"));
        LoopResult result = run(model, ScriptedTests.passing(), limits(5));
        assertEquals(RunOutcome.RETRIES_EXHAUSTED, result.outcome());
        assertEquals(3, model.callCount(), "the first try plus exactly 2 retries");
        assertTrue(result.message().contains("timeout"));
    }

    @Test
    void theRetryCounterStartsOverInEveryRound() {
        FakeModel model = new FakeModel().failRetriable("t").failRetriable("t").reply(readAction("a"))
                .failRetriable("t").failRetriable("t").reply(doneAction("ok"));
        assertEquals(RunOutcome.COMPLETED, run(model, ScriptedTests.passing(), limits(5)).outcome());
    }

    @Test
    void aHopelessModelFailureStopsAtOnceWithoutRetrying() {
        FakeModel model = new FakeModel().failFatal("not logged in").reply(doneAction("never reached"));
        LoopResult result = run(model, ScriptedTests.passing(), limits(5));
        assertEquals(RunOutcome.FATAL_FAILURE, result.outcome());
        assertEquals(1, model.callCount());
        assertTrue(result.message().contains("not logged in"));
    }

    @Test
    void anAnswerThatIsGibberishStopsAtOnce() {
        FakeModel model = new FakeModel().reply("banana").reply(doneAction("never reached"));
        LoopResult result = run(model, ScriptedTests.passing(), limits(5));
        assertEquals(RunOutcome.FATAL_FAILURE, result.outcome());
        assertEquals(1, model.callCount());
        assertEquals(1, result.rounds());
        assertTrue(result.message().contains("cannot be used"));
    }

    @Test
    void anUnknownActionStopsAtOnce() {
        FakeModel model = new FakeModel().reply("{\"action\":\"format_disk\"}");
        LoopResult result = run(model, ScriptedTests.passing(), limits(5));
        assertEquals(RunOutcome.FATAL_FAILURE, result.outcome());
    }

    @Test
    void askingForAForbiddenWriteStopsAtOnceAndWritesNothing() {
        FakeModel model = new FakeModel().reply(writeAction("PLAN.md", "hacked")).reply(doneAction("never reached"));
        LoopResult result = run(model, ScriptedTests.passing(), limits(5));
        assertEquals(RunOutcome.FATAL_FAILURE, result.outcome());
        assertEquals(1, model.callCount());
        assertFalse(Files.exists(root.resolve("PLAN.md")));
        assertTrue(result.filesWritten().isEmpty());
        assertTrue(result.message().contains("forbidden"));
        assertTrue(result.steps().get(0).observation().startsWith("forbidden:"));
    }

    @Test
    void askingToLeaveTheProjectOrReadASecretStopsAtOnce() throws IOException {
        Files.writeString(root.resolve(".env"), "TOKEN=1");
        assertEquals(RunOutcome.FATAL_FAILURE,
                run(new FakeModel().reply(readAction("../outside.txt")), ScriptedTests.passing(), limits(5)).outcome());
        assertEquals(RunOutcome.FATAL_FAILURE,
                run(new FakeModel().reply(readAction(".env")), ScriptedTests.passing(), limits(5)).outcome());
    }

    @Test
    void aMissingFileIsNotFatalTheModelIsToldAndCanRecover() {
        FakeModel model = new FakeModel().reply(readAction("missing.txt")).reply(doneAction("ok"));
        LoopResult result = run(model, ScriptedTests.passing(), limits(5));
        assertEquals(RunOutcome.COMPLETED, result.outcome());
        assertEquals("error: file not found: missing.txt", result.steps().get(0).observation());
    }

    // ---- the controller does not believe "done" ----

    @Test
    void aFailedFinalCheckMarksTheRunFailed() {
        FakeModel model = new FakeModel().reply(writeAction("hello.txt", "hi")).reply(doneAction("all done"));
        ScriptedTests failing = ScriptedTests.always(1, "1 test failed");
        LoopResult result = run(model, failing, limits(5));
        assertEquals(RunOutcome.FINAL_CHECK_FAILED, result.outcome());
        assertFalse(result.outcome().isSuccess());
        assertTrue(result.message().contains("exit code 1"));
        assertTrue(result.steps().get(1).observation().startsWith("controller check FAILED"));
    }

    @Test
    void aTimedOutFinalTestAlsoFailsTheRun() {
        FakeModel model = new FakeModel().reply(doneAction("done"));
        LoopResult result = run(model, ScriptedTests.timingOut(), limits(5));
        assertEquals(RunOutcome.FINAL_CHECK_FAILED, result.outcome());
        assertTrue(result.message().contains("timed out"));
    }

    @Test
    void theFinalCheckIsTheControllersOwnNotTheModelsClaim() {
        // The model claims success in its summary, and the check function says otherwise.
        FakeModel model = new FakeModel().reply(doneAction("everything passes, trust me"));
        AgentLoop loop = new AgentLoop(model, files, ScriptedTests.passing(),
                written -> java.util.Optional.of("a file is missing"), clock);
        LoopResult result = loop.run(contract, limits(5));
        assertEquals(RunOutcome.FINAL_CHECK_FAILED, result.outcome());
        assertTrue(result.message().contains("a file is missing"));
    }

    // ---- run_test details ----

    @Test
    void aFailingTestIsShownToTheModelWithItsOutput() {
        FakeModel model = new FakeModel().reply(runTestAction()).reply(doneAction("giving up"));
        ScriptedTests tests = ScriptedTests.always(1, "expected 5 but was 4");
        LoopResult result = run(model, tests, limits(5));
        String seen = result.steps().get(0).observation();
        assertTrue(seen.startsWith("test FAILED (exit code 1)"));
        assertTrue(seen.contains("expected 5 but was 4"));
    }

    @Test
    void veryLongTestOutputKeepsTheEndWhichHoldsTheResult() {
        String output = "noise\n".repeat(5_000) + "THE ERROR IS HERE";
        FakeModel model = new FakeModel().reply(runTestAction()).reply(doneAction("x"));
        LoopResult result = run(model, ScriptedTests.always(1, output), limits(5));
        String seen = result.steps().get(0).observation();
        assertTrue(seen.contains("THE ERROR IS HERE"));
        assertTrue(seen.contains("[start cut off]"));
        assertTrue(seen.length() < AgentLoop.TEST_OUTPUT_TAIL_CHARS + 200);
    }

    @Test
    void aTestRunThatTimesOutIsReportedToTheModel() {
        FakeModel model = new FakeModel().reply(runTestAction()).reply(doneAction("x"));
        LoopResult result = run(model, ScriptedTests.timingOut(), limits(5));
        assertTrue(result.steps().get(0).observation().startsWith("the test command timed out after 60 seconds"));
    }

    @Test
    void aTestCommandThatCannotStartIsReportedNotFatal() {
        FakeModel model = new FakeModel().reply(runTestAction()).reply(readAction("a"));
        LoopResult result = run(model, ScriptedTests.cannotStart(), limits(2));
        assertEquals(RunOutcome.STOPPED_MAX_ROUNDS, result.outcome());
        assertTrue(result.steps().get(0).observation().startsWith("error: cannot start"));
    }

    // ---- what the model is shown ----

    @Test
    void everyPromptHoldsTheWholeHistoryAndNoHarnessSecrets() throws IOException {
        Files.writeString(root.resolve("notes.txt"), "the notes text");
        FakeModel model = new FakeModel().reply(readAction("notes.txt")).reply(doneAction("ok"));
        run(model, ScriptedTests.passing(), limits(5));

        String first = model.prompts().get(0);
        String second = model.prompts().get(1);
        assertTrue(first.contains("HISTORY: nothing yet"));
        assertFalse(first.contains("the notes text"));
        assertTrue(second.contains("Round 1: you asked: read_file notes.txt"));
        assertTrue(second.contains("Result: the notes text"));
        for (String prompt : model.prompts()) {
            assertTrue(prompt.contains("GOAL: " + contract.goal()));
            assertTrue(prompt.contains("- hello.txt"));
            assertFalse(prompt.contains(RuntimeSupport.TEST_COMMAND), "the test command stays with the controller");
            assertFalse(prompt.contains("maxAttempts"));
            assertFalse(prompt.contains("dependsOn"));
        }
    }

    // ---- the result object ----

    @Test
    void theResultCannotBeChangedFromOutside() {
        LoopResult result = run(new FakeModel().reply(writeAction("hello.txt", "hi")).reply(doneAction("ok")),
                ScriptedTests.passing(), limits(5));
        assertThrows(UnsupportedOperationException.class, () -> result.steps().add(null));
        assertThrows(UnsupportedOperationException.class, () -> result.filesWritten().add("x"));
    }

    @Test
    void invalidLimitsAreRejected() {
        Duration minute = Duration.ofMinutes(1);
        assertThrows(IllegalArgumentException.class, () -> new LoopLimits(0, minute, 1, 0, minute));
        assertThrows(IllegalArgumentException.class, () -> new LoopLimits(1, Duration.ZERO, 1, 0, minute));
        assertThrows(IllegalArgumentException.class, () -> new LoopLimits(1, minute, 0, 0, minute));
        assertThrows(IllegalArgumentException.class, () -> new LoopLimits(1, minute, 1, -1, minute));
        assertThrows(IllegalArgumentException.class, () -> new LoopLimits(1, minute, 1, 0, Duration.ofSeconds(-1)));
        assertThrows(IllegalArgumentException.class, () -> new LoopLimits(1, null, 1, 0, minute));
    }

    @Test
    void theDefaultLimitsFollowTheStageTimeBudget() {
        LoopLimits normal = LoopLimits.forStage(contract); // 25 minutes in the toy form
        assertEquals(20, normal.maxRounds());
        assertEquals(Duration.ofMinutes(25), normal.maxDuration());
        assertEquals(Duration.ofMinutes(10), normal.testTimeout());
        assertEquals(2, normal.maxRetries());

        StageContract quick = new StageContract("P9.S2", "g", "a", ModelTier.MID, List.of("x.txt"), "i", List.of(),
                "cmd", "none", 3, 5);
        assertEquals(Duration.ofMinutes(5), LoopLimits.forStage(quick).testTimeout());
    }
}
