package com.algebra.lusql.harness.gate;

import java.util.List;

/**
 * The verdict of the green gate.
 *
 * @param green       true only if every step passed
 * @param failedStep  the first step that failed ("compile", "stage test", "all tests", "goal check"), or null if green
 * @param detail      the end of the failing output, or the problem found; empty if green
 * @param passedSteps the steps that passed before the failure, in order
 */
public record GateResult(boolean green, String failedStep, String detail, List<String> passedSteps) {

    public GateResult {
        passedSteps = List.copyOf(passedSteps);
    }

    /** One plain sentence for logs and prompts. */
    public String summary() {
        return green ? "green: all gate steps passed (" + String.join(", ", passedSteps) + ")"
                : "red at '" + failedStep + "': " + detail;
    }
}
