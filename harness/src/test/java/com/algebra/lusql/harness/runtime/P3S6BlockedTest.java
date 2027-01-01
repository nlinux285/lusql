package com.algebra.lusql.harness.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.harness.agents.FakeModel;
import com.algebra.lusql.harness.gate.StageOutcome;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Tests for the blocked action: parsing, prompt text, loop outcome and Stage outcome. */
class P3S6BlockedTest {

    private static final String BLOCKED = "{\"action\":\"blocked\",\"reason\":\"the interface is missing\"}";

    private final List<String> writtenPaths = new ArrayList<>();

    /** Returns a small file access stub that remembers the written paths. */
    private FileAccess files() {
        return new FileAccess() {
            @Override
            public String read(String path) {
                return "text";
            }

            @Override
            public String write(String path, String content) {
                writtenPaths.add(path);
                return "wrote";
            }

            @Override
            public boolean exists(String path) {
                return true;
            }
        };
    }

    /** Runs the loop with the given scripted model and a final check that always passes. */
    private LoopResult run(FakeModel model) throws Exception {
        AgentLoop loop = new AgentLoop(model, files(), null, written -> Optional.empty(), Clock.systemUTC());
        return loop.run(RuntimeSupport.contract(), RuntimeSupport.limits(5));
    }

    @Test
    void parsesBlocked() throws Exception {
        assertEquals(new Action.Blocked("the interface is missing"), ActionParser.parse(BLOCKED));
    }

    @Test
    void parsesFencedBlocked() throws Exception {
        assertEquals(new Action.Blocked("the interface is missing"), ActionParser.parse("```json\n" + BLOCKED + "\n```"));
    }

    @Test
    void rejectsBadBlocked() {
        assertThrows(ActionException.class, () -> ActionParser.parse("{\"action\":\"blocked\"}"));
        assertThrows(ActionException.class, () -> ActionParser.parse("{\"action\":\"blocked\",\"reason\":\"   \"}"));
        assertThrows(ActionException.class, () -> ActionParser.parse("{\"action\":\"blocked\",\"reason\":\"x\",\"extra\":\"y\"}"));
        assertThrows(ActionException.class, () -> ActionParser.parse("{\"action\":\"blocked\",\"reason\":42}"));
    }

    @Test
    void unknownActionMessageMentionsBlocked() {
        ActionException e = assertThrows(ActionException.class, () -> ActionParser.parse("{\"action\":\"fly\"}"));
        assertTrue(e.getMessage().contains("blocked"));
    }

    @Test
    void describesBlocked() {
        assertEquals("blocked: why", new Action.Blocked("why").describe());
    }

    @Test
    void promptMentionsBlocked() throws Exception {
        String prompt = PromptBuilder.build(RuntimeSupport.contract(), List.of());
        assertTrue(prompt.contains("blocked"));
        assertTrue(prompt.contains("Answer with exactly ONE JSON object"));
    }

    @Test
    void blockedFirstStopsTheLoop() throws Exception {
        LoopResult result = run(new FakeModel().reply(BLOCKED));
        assertEquals(RunOutcome.BLOCKED, result.outcome());
        assertTrue(result.message().contains("the interface is missing"));
        assertEquals(1, result.steps().size());
        assertTrue(String.valueOf(result.steps().get(0).action()).startsWith("blocked: "));
        assertTrue(result.filesWritten().isEmpty());
        assertFalse(RunOutcome.BLOCKED.isSuccess());
    }

    @Test
    void blockedAfterWriteKeepsWrittenFiles() throws Exception {
        LoopResult result = run(new FakeModel().reply(RuntimeSupport.writeAction("hello.txt", "hi")).reply(BLOCKED));
        assertEquals(RunOutcome.BLOCKED, result.outcome());
        assertTrue(result.filesWritten().toString().contains("hello.txt"));
        assertEquals(2, result.steps().size());
    }

    @Test
    void blockedStopsBeforeLaterAnswers() throws Exception {
        LoopResult result = run(new FakeModel().reply(BLOCKED).reply(RuntimeSupport.doneAction("finished")));
        assertEquals(RunOutcome.BLOCKED, result.outcome());
        assertEquals(1, result.steps().size());
    }

    @Test
    void doneStillCompletes() throws Exception {
        LoopResult result = run(new FakeModel().reply(RuntimeSupport.doneAction("finished")));
        assertEquals(RunOutcome.COMPLETED, result.outcome());
    }

    @Test
    void stageOutcomeBlocked() {
        assertFalse(StageOutcome.STOPPED_BLOCKED.isGreen());
        assertEquals(StageOutcome.STOPPED_BLOCKED, StageOutcome.valueOf("STOPPED_BLOCKED"));
    }
}
