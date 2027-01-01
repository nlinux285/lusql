package com.algebra.lusql.harness.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.harness.agents.FakeModel;
import java.time.Clock;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Checks that real runs forgive up to two unreadable answers in a row, while the normal loop stops at once. */
class P3S7RetryTest {

    private static final String BAD = "banana";

    private static final FinalStateCheck PASS = written -> Optional.empty();

    /** A file stub where every operation succeeds. */
    private static FileAccess files() {
        return new FileAccess() {
            @Override
            public String read(String path) {
                return "text";
            }

            @Override
            public String write(String path, String content) {
                return "wrote";
            }

            @Override
            public boolean exists(String path) {
                return true;
            }
        };
    }

    /** A file stub that refuses every write. */
    private static FileAccess forbidding() {
        return new FileAccess() {
            @Override
            public String read(String path) {
                return "text";
            }

            @Override
            public String write(String path, String content) {
                throw new ActionException("not allowed");
            }

            @Override
            public boolean exists(String path) {
                return true;
            }
        };
    }

    private static AgentLoop retrying(FakeModel model, FileAccess files) {
        return AgentLoop.retryingBadAnswers(model, files, null, PASS, Clock.systemUTC());
    }

    private static AgentLoop normal(FakeModel model, FileAccess files) {
        return new AgentLoop(model, files, null, PASS, Clock.systemUTC());
    }

    private static String done() {
        return RuntimeSupport.doneAction("finished");
    }

    @Test
    void normalLoopStillStopsAtOnce() throws Exception {
        FakeModel model = new FakeModel().reply(BAD).reply(done());
        LoopResult result = normal(model, files()).run(RuntimeSupport.contract(), RuntimeSupport.limits(10));
        assertEquals(RunOutcome.FATAL_FAILURE, result.outcome());
        assertEquals(1, model.callCount());
        assertTrue(result.message().contains("cannot be used"));
    }

    @Test
    void oneBadAnswerIsForgiven() throws Exception {
        FakeModel model = new FakeModel().reply(BAD).reply(done());
        LoopResult result = retrying(model, files()).run(RuntimeSupport.contract(), RuntimeSupport.limits(10));
        assertEquals(RunOutcome.COMPLETED, result.outcome());
        assertEquals(2, model.callCount());
        assertEquals(2, result.steps().size());
        assertEquals("(answer not understood)", result.steps().get(0).action());
        assertTrue(result.steps().get(0).observation().contains("Reminder"));
        assertTrue(result.steps().get(0).observation().contains("ONE JSON"));
    }

    @Test
    void twoBadAnswersAreForgiven() throws Exception {
        FakeModel model = new FakeModel().reply(BAD).reply(BAD).reply(done());
        LoopResult result = retrying(model, files()).run(RuntimeSupport.contract(), RuntimeSupport.limits(10));
        assertEquals(RunOutcome.COMPLETED, result.outcome());
        assertEquals(3, model.callCount());
    }

    @Test
    void thirdBadAnswerInARowStopsTheRun() throws Exception {
        FakeModel model = new FakeModel().reply(BAD).reply(BAD).reply(BAD).reply(done());
        LoopResult result = retrying(model, files()).run(RuntimeSupport.contract(), RuntimeSupport.limits(10));
        assertEquals(RunOutcome.FATAL_FAILURE, result.outcome());
        assertTrue(result.message().contains("cannot be used"));
        assertEquals(3, model.callCount());
        assertEquals(3, result.steps().size());
        assertFalse(result.steps().get(2).observation().contains("Reminder"));
    }

    @Test
    void countIsOnlyInARow() throws Exception {
        FakeModel model = new FakeModel()
                .reply(BAD)
                .reply(RuntimeSupport.readAction("a.txt"))
                .reply(BAD)
                .reply(RuntimeSupport.readAction("a.txt"))
                .reply(BAD)
                .reply(done());
        LoopResult result = retrying(model, files()).run(RuntimeSupport.contract(), RuntimeSupport.limits(10));
        assertEquals(RunOutcome.COMPLETED, result.outcome());
        assertEquals(6, model.callCount());
    }

    @Test
    void retriesUseRounds() throws Exception {
        FakeModel model = new FakeModel().reply(BAD).reply(BAD).reply(done());
        LoopResult result = retrying(model, files()).run(RuntimeSupport.contract(), RuntimeSupport.limits(2));
        assertEquals(RunOutcome.STOPPED_MAX_ROUNDS, result.outcome());
        assertEquals(2, model.callCount());
    }

    @Test
    void unknownActionIsForgiven() throws Exception {
        FakeModel model = new FakeModel().reply("{\"action\":\"format_disk\"}").reply(done());
        LoopResult result = retrying(model, files()).run(RuntimeSupport.contract(), RuntimeSupport.limits(10));
        assertEquals(RunOutcome.COMPLETED, result.outcome());
    }

    @Test
    void forbiddenWriteStillStopsAtOnce() throws Exception {
        FakeModel model = new FakeModel().reply(RuntimeSupport.writeAction("hello.txt", "x")).reply(done());
        LoopResult result = retrying(model, forbidding()).run(RuntimeSupport.contract(), RuntimeSupport.limits(10));
        assertEquals(RunOutcome.FATAL_FAILURE, result.outcome());
        assertEquals(1, model.callCount());
    }

    @Test
    void hopelessModelFailureStillStopsAtOnce() throws Exception {
        FakeModel model = new FakeModel().failFatal("not logged in").reply(done());
        LoopResult result = retrying(model, files()).run(RuntimeSupport.contract(), RuntimeSupport.limits(10));
        assertEquals(RunOutcome.FATAL_FAILURE, result.outcome());
        assertEquals(1, model.callCount());
    }

    @Test
    void constantIsTwo() {
        assertEquals(2, AgentLoop.MAX_BAD_ANSWERS_IN_A_ROW);
    }
}
