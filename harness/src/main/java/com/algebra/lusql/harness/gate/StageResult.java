package com.algebra.lusql.harness.gate;

import com.algebra.lusql.harness.runtime.LoopResult;
import java.time.Duration;
import java.util.List;

/**
 * The report of a gated Stage run.
 *
 * @param outcome      how it ended
 * @param message      one plain sentence saying why
 * @param attemptsUsed fix attempts that were counted (the write phase and stops by lock, dispute or model failure are not)
 * @param attempts     what happened in each counted attempt
 * @param writePhase   the model loop of the write phase (null if it never started)
 * @param elapsed      time from the start of the write phase
 * @param dispute      the test dispute, if the run ended with one, otherwise null
 */
public record StageResult(
        StageOutcome outcome,
        String message,
        int attemptsUsed,
        List<AttemptRecord> attempts,
        LoopResult writePhase,
        Duration elapsed,
        DisputeNote dispute) {

    public StageResult {
        attempts = List.copyOf(attempts);
    }

    /** What happened in one counted fix attempt. */
    public record AttemptRecord(int number, String verdict) {
    }
}
