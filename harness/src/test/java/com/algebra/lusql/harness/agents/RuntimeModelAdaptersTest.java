package com.algebra.lusql.harness.agents;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.harness.contract.ModelTier;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** P1.S2.T1 and T5: the scripted fake model, and the logic of the real adapter (with a stub in place of the program). */
class RuntimeModelAdaptersTest {

    /** A real answer printed by `claude -p --output-format json`, cut down to the fields that matter. */
    private static final String REAL_OUTPUT = """
            {"duration_api_ms":623,"stop_reason":"end_turn","session_id":"x","total_cost_usd":0.000042109999999999995,
             "usage":{"input_tokens":2,"cache_creation_input_tokens":0,"cache_read_input_tokens":3991,"output_tokens":4,
             "server_tool_use":{"web_search_requests":0}},"is_error":false,"num_turns":1,"subtype":"success",
             "api_error_status":null,"result":"pong","type":"result"}
            """;

    // ---- FakeModel ----

    @Test
    void theFakeModelPlaysItsScriptInOrder() throws Exception {
        FakeModel model = new FakeModel().reply("one").reply("two", 7, 9);
        ModelReply first = model.ask(ModelTier.MID, "p1");
        ModelReply second = model.ask(ModelTier.STRONG, "p2");
        assertEquals("one", first.text());
        assertEquals("two", second.text());
        assertEquals(16, second.totalTokens());
        assertEquals(List.of("p1", "p2"), model.prompts());
        assertEquals(List.of(ModelTier.MID, ModelTier.STRONG), model.tiers());
        assertEquals(2, model.callCount());
    }

    @Test
    void theFakeModelCanFailInBothWays() {
        FakeModel model = new FakeModel().failRetriable("busy").failFatal("broken");
        ModelFailureException first = assertThrows(ModelFailureException.class, () -> model.ask(ModelTier.MID, "p"));
        assertTrue(first.retriable());
        assertEquals("busy", first.getMessage());
        ModelFailureException second = assertThrows(ModelFailureException.class, () -> model.ask(ModelTier.MID, "p"));
        assertFalse(second.retriable());
    }

    @Test
    void anUsedUpScriptFailsFatallyInsteadOfLoopingForever() {
        FakeModel model = new FakeModel().reply("only");
        assertDoesNotThrowAsk(model);
        ModelFailureException error = assertThrows(ModelFailureException.class, () -> model.ask(ModelTier.MID, "p"));
        assertFalse(error.retriable());
        assertTrue(error.getMessage().contains("used up"));
    }

    private static void assertDoesNotThrowAsk(FakeModel model) {
        try {
            model.ask(ModelTier.MID, "p");
        } catch (ModelFailureException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void theFakeModelCanRepeatTheLastAnswerForever() throws Exception {
        FakeModel model = new FakeModel().reply("first").thenRepeat("again");
        assertEquals("first", model.ask(ModelTier.MID, "p").text());
        for (int i = 0; i < 50; i++) {
            assertEquals("again", model.ask(ModelTier.MID, "p").text());
        }
    }

    @Test
    void theFakeModelRunsItsHookBeforeEveryCall() throws Exception {
        int[] counter = {0};
        FakeModel model = new FakeModel().thenRepeat("x").beforeEachCall(() -> counter[0]++);
        model.ask(ModelTier.MID, "p");
        model.ask(ModelTier.MID, "p");
        assertEquals(2, counter[0]);
    }

    @Test
    void repliesRejectNonsense() {
        assertThrows(IllegalArgumentException.class, () -> new ModelReply(null, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new ModelReply("x", -1, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new ModelReply("x", 0, -1, 0));
        assertThrows(IllegalArgumentException.class, () -> new ModelReply("x", 0, 0, -0.5));
    }

    // ---- ClaudeCliModel: the command ----

    private static final Path WORK = Path.of("work");
    private static final Duration LIMIT = Duration.ofSeconds(90);

    private static ClaudeCliModel model(ProcessRunner runner) {
        return new ClaudeCliModel(runner, "claude", WORK, LIMIT, ClaudeCliModel.defaultModels());
    }

    @Test
    void theDefaultModelMappingIsTheAgreedOne() {
        Map<ModelTier, String> models = ClaudeCliModel.defaultModels();
        assertEquals("claude-opus-5-5", models.get(ModelTier.STRONG));
        assertEquals("claude-sonnet-5-5", models.get(ModelTier.MID));
        assertEquals("claude-haiku-5-5", models.get(ModelTier.LIGHT));
    }

    @Test
    void theCommandSwitchesOffClaudeCodesOwnToolsAndNamesTheModel() {
        ClaudeCliModel model = model((c, w, s, t) -> null);
        assertEquals(List.of("claude", "-p", "--model", "claude-opus-5-5", "--output-format", "json", "--tools", "",
                "--no-session-persistence"), model.command(ModelTier.STRONG));
        assertTrue(model.command(ModelTier.MID).contains("claude-sonnet-5-5"));
        assertTrue(model.command(ModelTier.LIGHT).contains("claude-haiku-5-5"));
    }

    @Test
    void aTierWithoutAModelIsAProgrammingError() {
        Map<ModelTier, String> only = new EnumMap<>(ModelTier.class);
        only.put(ModelTier.STRONG, "m");
        ClaudeCliModel partial = new ClaudeCliModel((c, w, s, t) -> null, "claude", WORK, LIMIT, only);
        assertThrows(IllegalArgumentException.class, () -> partial.command(ModelTier.LIGHT));
    }

    @Test
    void thePromptGoesInThroughStandardInputNotTheCommandLine() throws Exception {
        List<Object> seen = new ArrayList<>();
        ClaudeCliModel model = model((command, workDir, stdin, timeout) -> {
            seen.add(command);
            seen.add(workDir);
            seen.add(stdin);
            seen.add(timeout);
            return new ProcessRunner.ProcessResult(0, REAL_OUTPUT, "", false);
        });
        model.ask(ModelTier.MID, "THE PROMPT with \"quotes\" and \u00e9");
        assertFalse(seen.get(0).toString().contains("THE PROMPT"));
        assertEquals(WORK, seen.get(1));
        assertEquals("THE PROMPT with \"quotes\" and \u00e9", seen.get(2));
        assertEquals(LIMIT, seen.get(3));
    }

    // ---- ClaudeCliModel: reading the answer ----

    @Test
    void aRealAnswerIsReadWithTextTokensAndCost() throws Exception {
        ModelReply reply = model((c, w, s, t) -> new ProcessRunner.ProcessResult(0, REAL_OUTPUT, "", false))
                .ask(ModelTier.LIGHT, "p");
        assertEquals("pong", reply.text());
        assertEquals(2 + 0 + 3991, reply.inputTokens());
        assertEquals(4, reply.outputTokens());
        assertEquals(0.00004211, reply.costUsd(), 1e-9);
    }

    @Test
    void missingUsageAndCostDefaultToZero() throws Exception {
        ModelReply reply = ClaudeCliModel.parse("{\"result\":\"hi\"}");
        assertEquals("hi", reply.text());
        assertEquals(0, reply.totalTokens());
        assertEquals(0.0, reply.costUsd());
    }

    @Test
    void anErrorFlagFromClaudeIsFailureAndTheStatusDecidesIfItIsTemporary() {
        ModelFailureException busy = assertThrows(ModelFailureException.class, () -> ClaudeCliModel.parse(
                "{\"is_error\":true,\"api_error_status\":529,\"result\":\"Overloaded\"}"));
        assertTrue(busy.retriable());
        ModelFailureException limited = assertThrows(ModelFailureException.class, () -> ClaudeCliModel.parse(
                "{\"is_error\":true,\"api_error_status\":429,\"result\":\"slow down\"}"));
        assertTrue(limited.retriable());
        ModelFailureException bad = assertThrows(ModelFailureException.class, () -> ClaudeCliModel.parse(
                "{\"is_error\":true,\"api_error_status\":400,\"result\":\"Credit balance is too low\"}"));
        assertFalse(bad.retriable());
        assertTrue(bad.getMessage().contains("Credit balance"));
        ModelFailureException noStatus = assertThrows(ModelFailureException.class, () -> ClaudeCliModel.parse(
                "{\"is_error\":true,\"api_error_status\":null,\"result\":\"Invalid login\"}"));
        assertFalse(noStatus.retriable());
    }

    @Test
    void outputThatIsNotTheExpectedJsonIsFatal() {
        for (String output : List.of("", "pong", "[]", "42", "{", "{\"is_error\":false}", "{\"result\":5}")) {
            ModelFailureException error = assertThrows(ModelFailureException.class, () -> ClaudeCliModel.parse(output),
                    "output: " + output);
            assertFalse(error.retriable(), "output: " + output);
        }
    }

    // ---- ClaudeCliModel: how the program ended ----

    @Test
    void aTimeoutIsTemporary() {
        ClaudeCliModel model = model((c, w, s, t) -> new ProcessRunner.ProcessResult(-1, "", "", true));
        ModelFailureException error = assertThrows(ModelFailureException.class, () -> model.ask(ModelTier.MID, "p"));
        assertTrue(error.retriable());
        assertTrue(error.getMessage().contains("90 seconds"));
    }

    @Test
    void aNonZeroExitIsFatalUnlessTheTextSaysBusyOrOffline() {
        ClaudeCliModel loggedOut = model((c, w, s, t) -> new ProcessRunner.ProcessResult(1, "", "Not logged in\nmore", false));
        ModelFailureException fatal = assertThrows(ModelFailureException.class, () -> loggedOut.ask(ModelTier.MID, "p"));
        assertFalse(fatal.retriable());
        assertTrue(fatal.getMessage().contains("Not logged in"));
        assertFalse(fatal.getMessage().contains("more"), "only the first line is quoted");

        ClaudeCliModel busy = model((c, w, s, t) -> new ProcessRunner.ProcessResult(1, "API Error: overloaded", "", false));
        assertTrue(assertThrows(ModelFailureException.class, () -> busy.ask(ModelTier.MID, "p")).retriable());

        ClaudeCliModel offline = model((c, w, s, t) -> new ProcessRunner.ProcessResult(1, "", "connection reset", false));
        assertTrue(assertThrows(ModelFailureException.class, () -> offline.ask(ModelTier.MID, "p")).retriable());
    }

    @Test
    void aProgramThatCannotBeStartedIsFatal() {
        ClaudeCliModel model = model((c, w, s, t) -> {
            throw new IOException("Cannot run program \"claude\"");
        });
        ModelFailureException error = assertThrows(ModelFailureException.class, () -> model.ask(ModelTier.MID, "p"));
        assertFalse(error.retriable());
        assertTrue(error.getMessage().contains("could not start 'claude'"));
    }
}
