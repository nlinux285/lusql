package com.algebra.lusql.harness.runtime;

import com.algebra.lusql.harness.contract.StageContract;
import java.util.List;

/**
 * Builds the text sent to the model in every round. The model keeps no memory between calls, so
 * each prompt holds the whole story so far. It contains what the model needs: the goal, the
 * interface, the allowed files, what is out of scope, the answer format, a short paragraph of
 * economy rules (the round limit, write each file once, run the test early, say done when it
 * passes) and the history. Other harness rules, such as the test command, are not included.
 */
public final class PromptBuilder {

    static final int MAX_OBSERVATION_CHARS = 40_000;

    private PromptBuilder() {
    }

    public static String build(StageContract contract, List<StepRecord> history) {
        return build(contract, history, "");
    }

    /** @param extraInstructions text for this run only (for example "fix attempt 2: the test failed with ..."), or "" */
    public static String build(StageContract contract, List<StepRecord> history, String extraInstructions) {
        StringBuilder text = new StringBuilder();
        text.append("You are the agent '").append(contract.agent()).append("' working on Stage ")
                .append(contract.id()).append(" of a project.\n\n");
        text.append("GOAL: ").append(contract.goal()).append("\n\n");
        text.append("INTERFACE TO BUILD: ").append(contract.interfaceSpec()).append("\n\n");
        text.append("OUT OF SCOPE (do not touch): ").append(contract.outOfScope()).append("\n\n");
        text.append("You may WRITE only files that match these patterns:\n");
        for (String pattern : contract.allowedFiles()) {
            text.append("- ").append(pattern).append('\n');
        }
        text.append("You may READ any project file except secrets.\n\n");
        text.append("Answer with exactly ONE JSON object and nothing else. The allowed answers are:\n");
        text.append("{\"action\":\"read_file\",\"path\":\"relative/path\"}\n");
        text.append("{\"action\":\"write_file\",\"path\":\"relative/path\",\"content\":\"the complete new file content\"}\n");
        text.append("{\"action\":\"edit_file\",\"path\":\"relative/path\",\"old_text\":\"exact text that occurs exactly once in the file\",\"new_text\":\"the replacement\"}   ");
        text.append("(use it for a small change to an existing file instead of rewriting the whole file; ");
        text.append("if old_text is not found exactly once nothing changes and you get an error)\n");
        text.append("{\"action\":\"run_test\"}   (runs this Stage's test; you cannot choose the command)\n");
        text.append("{\"action\":\"dispute_test\",\"test\":\"path of the test\",\"reason\":\"why you think the test is wrong\"}   ");
        text.append("(use this instead of changing a test: you must never change a locked test)\n");
        text.append("{\"action\":\"done\",\"summary\":\"what you did\"}\n");
        text.append("{\"action\":\"blocked\",\"reason\":\"why you cannot continue\"}   ");
        text.append("(use this when you are stuck and cannot finish honestly: the run stops and your reason is shown to the human; never pretend to be done)\n");
        text.append("Paths are relative, use '/' and never contain '..'. After 'done' the controller checks the result itself. ");
        text.append("Any other answer stops the run.\n\n");
        text.append(economyRules()).append("\n\n");
        if (extraInstructions != null && !extraInstructions.isBlank()) {
            text.append("INSTRUCTIONS FOR THIS RUN:\n").append(extraInstructions.strip()).append("\n\n");
        }
        if (history.isEmpty()) {
            text.append("HISTORY: nothing yet. Choose your first action.\n");
        } else {
            text.append("HISTORY SO FAR:\n");
            for (StepRecord step : history) {
                text.append("Round ").append(step.round()).append(": you asked: ").append(step.action()).append('\n');
                text.append("Result: ").append(clip(step.observation())).append("\n\n");
            }
            text.append("Choose your next action.\n");
        }
        return text.toString();
    }

    static String economyRules() {
        return "ECONOMY RULES: you have at most " + LoopLimits.DEFAULT_ROUNDS + " rounds in total, so be economical. "
                + "Write each file once. Never read a file back after writing it. "
                + "Run the Stage test early with run_test, fix only what fails, and say done as soon as it passes.";
    }

    private static String clip(String observation) {
        if (observation.length() <= MAX_OBSERVATION_CHARS) {
            return observation;
        }
        return observation.substring(0, MAX_OBSERVATION_CHARS) + "\n[cut off in the history]";
    }
}
