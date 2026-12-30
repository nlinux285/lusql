package com.algebra.lusql.harness.runtime;

import java.time.Duration;
import java.util.List;
import java.util.Set;

/**
 * What a finished model loop reports.
 *
 * @param outcome      how it ended
 * @param message      one plain sentence saying why
 * @param steps        every round, in order
 * @param totalTokens  tokens used by all model calls
 * @param costUsd      cost of all model calls in US dollars
 * @param elapsed      how long the loop ran
 * @param filesWritten the files the model wrote
 * @param dispute      the test dispute the model filed (outcome TEST_DISPUTE), otherwise null
 */
public record LoopResult(
        RunOutcome outcome,
        String message,
        List<StepRecord> steps,
        long totalTokens,
        double costUsd,
        Duration elapsed,
        Set<String> filesWritten,
        Action.DisputeTest dispute) {

    public LoopResult {
        steps = List.copyOf(steps);
        filesWritten = Set.copyOf(filesWritten);
    }

    public int rounds() {
        return steps.size();
    }
}
