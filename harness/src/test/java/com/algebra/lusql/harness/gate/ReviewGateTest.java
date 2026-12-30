package com.algebra.lusql.harness.gate;

import static com.algebra.lusql.harness.gate.GateSupport.ALL;
import static com.algebra.lusql.harness.gate.GateSupport.COMPILE;
import static com.algebra.lusql.harness.gate.GateSupport.done;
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
import com.algebra.lusql.harness.state.RunStateStore;
import com.algebra.lusql.harness.state.RunStatus;
import com.algebra.lusql.harness.trace.TraceEvent;
import com.algebra.lusql.harness.trace.TraceReader;
import com.algebra.lusql.harness.trace.TraceWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * P1.S4.T1 and T2 together: the bounded fix with the independent review and the trace switched on.
 * A reviewer's "no" must block done, and a traced run must leave a proper tree.
 */
class ReviewGateTest {

    static final String TEST_FILE = "src/test/ATest.txt";

    @TempDir
    Path root;

    MutableClock clock = new MutableClock();
    Shell shell = new Shell();
    FakeModel model = new FakeModel();
    RunStateStore stateStore;
    LoopLimits limits = new LoopLimits(10, Duration.ofMinutes(25), 1_000_000, 2, Duration.ofMinutes(1));
    List<Set<String>> filesSeenByReviewer = new ArrayList<>();

    @BeforeEach
    void setUp() {
        stateStore = new RunStateStore(root.resolve("state/run.json"));
    }

    private StageResult run(FinalReview review, TraceWriter trace) throws IOException {
        LogWriter log = new LogWriter(root.resolve("LOG.md"), root.resolve("state/log.checkpoint.json"), clock);
        return new BoundedFix(root, model, shell, new GateCommands(COMPILE, ALL), TestLock.standard(), stateStore, log,
                new DisputeStore(root.resolve("state/dispute.json")), clock, review, trace)
                        .run(GateSupport.contract(), limits);
    }

    private FinalReview reviewer(boolean approve, String reason) {
        return (contract, files, gate) -> {
            filesSeenByReviewer.add(files);
            assertTrue(gate.green(), "the reviewer is only asked when the gate is green");
            return new ReviewVerdict(approve, reason, 40, 0.002);
        };
    }

    private void greenWritePhase() {
        model.reply(write("src/main/A.txt", "v1")).reply(write(TEST_FILE, "t")).reply(done());
    }

    private String log() throws IOException {
        return Files.readString(root.resolve("LOG.md"), StandardCharsets.UTF_8);
    }

    @Test
    void aReviewerNoBlocksDoneEvenWhenTheGateIsGreen() throws IOException {
        greenWritePhase();
        StageResult result = run(reviewer(false, "the test is trivial"), TraceWriter.disabled());

        assertEquals(StageOutcome.STOPPED_REVIEW_REJECTED, result.outcome());
        assertFalse(result.outcome().isGreen());
        assertTrue(result.message().contains("the test is trivial"));
        assertNotNull(result.review());
        assertFalse(result.review().approved());
        assertEquals(RunStatus.STOPPED, stateStore.load().orElseThrow().status(), "not waiting for approval");
        assertTrue(log().contains("STOPPED (STOPPED_REVIEW_REJECTED)"));
        assertFalse(log().contains("waiting for the human (--approve"));
    }

    @Test
    void aReviewerYesLetsTheStageWaitForApproval() throws IOException {
        greenWritePhase();
        StageResult result = run(reviewer(true, "good work"), TraceWriter.disabled());

        assertEquals(StageOutcome.GREEN, result.outcome());
        assertTrue(result.review().approved());
        assertTrue(result.message().contains("good work"));
        assertEquals(RunStatus.WAITING_FOR_APPROVAL, stateStore.load().orElseThrow().status());
    }

    @Test
    void theReviewerSeesTheFilesTheAgentWrote() throws IOException {
        greenWritePhase();
        run(reviewer(true, "ok"), TraceWriter.disabled());
        assertEquals(1, filesSeenByReviewer.size());
        assertEquals(Set.of("src/main/A.txt", TEST_FILE), filesSeenByReviewer.get(0));
    }

    @Test
    void theReviewerIsNotAskedWhenTheGateStaysRed() throws IOException {
        greenWritePhase();
        shell.failAlways(GateSupport.STAGE, "boom");
        model.thenRepeat(write("src/main/A.txt", "v" + System.nanoTime()));
        StageResult result = run(reviewer(true, "never used"), TraceWriter.disabled());
        assertNotEquals(StageOutcome.GREEN, result.outcome());
        assertTrue(filesSeenByReviewer.isEmpty());
        assertNull(result.review());
    }

    private static void assertNotEquals(Object unexpected, Object actual) {
        org.junit.jupiter.api.Assertions.assertNotEquals(unexpected, actual);
    }

    @Test
    void theStageResultListsEveryFileWrittenIncludingFixAttempts() throws IOException {
        model.reply(write("src/main/A.txt", "v1")).reply(write(TEST_FILE, "t")).reply(done());
        shell.failOnce(GateSupport.STAGE, "red once");
        model.reply(write("src/main/B.txt", "fix")).reply(done());
        StageResult result = run(reviewer(true, "ok"), TraceWriter.disabled());
        assertEquals(StageOutcome.GREEN, result.outcome());
        assertEquals(Set.of("src/main/A.txt", "src/main/B.txt", TEST_FILE), result.filesWritten());
    }

    @Test
    void aTracedRunIsAProperTreeWithTheRightParts() throws IOException {
        greenWritePhase();
        Path file = root.resolve("traces/t.jsonl");
        TraceWriter trace = new TraceWriter(file, "t", clock);
        TraceWriter.Span top = trace.open(null, "stage", "toy-agent", "mid");
        LogWriter log = new LogWriter(root.resolve("LOG.md"), root.resolve("state/log.checkpoint.json"), clock);
        StageResult result = new BoundedFix(root, model, shell, new GateCommands(COMPILE, ALL), TestLock.standard(),
                stateStore, log, new DisputeStore(root.resolve("state/dispute.json")), clock, reviewer(true, "ok"), trace)
                        .run(GateSupport.contract(), limits, top);
        top.close("done");

        List<TraceEvent> events = TraceReader.read(file);
        TraceReader.requireValid(events);
        TraceEvent rootEvent = TraceReader.root(events);
        List<String> tools = events.stream().map(TraceEvent::tool).toList();
        for (String expected : List.of("stage", "write_phase", "write_file", "done", "lock", "gate", "review")) {
            assertTrue(tools.contains(expected), expected + " missing from " + tools);
        }
        assertEquals(1, events.stream().filter(e -> e.parentId() == null).count());
        assertEquals(StageOutcome.GREEN, result.outcome());
        assertTrue(rootEvent.tokens() > 0, "the root carries the total tokens");
        assertTrue(rootEvent.costUsd() >= 0.002 - 1e-9, "the reviewer's cost is in the root total");
        TraceEvent review = events.stream().filter(e -> e.tool().equals("review")).findFirst().orElseThrow();
        assertEquals(rootEvent.id(), review.parentId());
        assertEquals(40, review.tokens());
    }

    @Test
    void aRunWithoutAParentOwnsItsRootSpan() throws IOException {
        greenWritePhase();
        Path file = root.resolve("traces/own.jsonl");
        run(reviewer(true, "ok"), new TraceWriter(file, "own", clock));
        List<TraceEvent> events = TraceReader.read(file);
        TraceReader.requireValid(events);
        assertEquals("stage", TraceReader.root(events).tool());
    }

    @Test
    void theOldConstructorStillWorksWithNoReviewAndNoTrace() throws IOException {
        greenWritePhase();
        LogWriter log = new LogWriter(root.resolve("LOG.md"), root.resolve("state/log.checkpoint.json"), clock);
        StageResult result = new BoundedFix(root, model, shell, new GateCommands(COMPILE, ALL), TestLock.standard(),
                stateStore, log, new DisputeStore(root.resolve("state/dispute.json")), clock)
                        .run(GateSupport.contract(), limits);
        assertEquals(StageOutcome.GREEN, result.outcome());
        assertTrue(result.review().approved());
        assertFalse(Files.exists(root.resolve("traces")));
    }
}
