package com.algebra.lusql.harness.runtime;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class P1S5PromptBuilderTest {

    private static StepRecord step(String observation) {
        return new StepRecord(1, "read_file big.txt", observation, 0, 0, 0.0, 0L);
    }

    @Test
    void observationOf20000CharactersAppearsWhole() {
        String observation = "x".repeat(20_000);
        String prompt = PromptBuilder.build(RuntimeSupport.contract(), List.of(step(observation)));
        assertTrue(prompt.contains(observation));
        assertFalse(prompt.contains("[cut off in the history]"));
    }

    @Test
    void observationOf50000CharactersIsCutAt40000() {
        String observation = "x".repeat(50_000);
        String prompt = PromptBuilder.build(RuntimeSupport.contract(), List.of(step(observation)));
        assertTrue(prompt.contains("x".repeat(40_000) + "\n[cut off in the history]"));
        assertFalse(prompt.contains("x".repeat(40_001)));
    }

    @Test
    void everyPromptContainsEconomyRules() {
        String rounds = String.valueOf(LoopLimits.DEFAULT_ROUNDS);
        assertTrue(rounds.equals("20"));
        List<String> prompts = List.of(
                PromptBuilder.build(RuntimeSupport.contract(), List.of()),
                PromptBuilder.build(RuntimeSupport.contract(), List.of(), "fix attempt 2"),
                PromptBuilder.build(RuntimeSupport.contract(), List.of(step("ok")), ""));
        for (String prompt : prompts) {
            String lower = prompt.toLowerCase();
            assertTrue(prompt.contains("20"), prompt);
            assertTrue(lower.contains("round"), prompt);
            assertTrue(lower.contains("once"), prompt);
            assertTrue(lower.contains("run_test"), prompt);
            assertTrue(lower.contains("done"), prompt);
        }
    }

    @Test
    void existingSentencesAreKept() {
        String prompt = PromptBuilder.build(RuntimeSupport.contract(), List.of());
        assertTrue(prompt.contains("You may READ any project file except secrets."));
        assertTrue(prompt.contains("HISTORY: nothing yet. Choose your first action."));
    }
}
