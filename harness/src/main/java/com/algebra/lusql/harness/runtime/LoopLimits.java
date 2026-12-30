package com.algebra.lusql.harness.runtime;

import com.algebra.lusql.harness.contract.StageContract;
import java.time.Duration;

/**
 * The three limits that keep a model loop from running forever or burning the allowance, plus the
 * retry limit for temporary failures.
 *
 * @param maxRounds   most model answers per run
 * @param maxDuration most time per run
 * @param maxTokens   most tokens (read plus written, all rounds together); checked after each round
 * @param maxRetries  how many times a temporary failure is retried within one round
 * @param testTimeout most time for one test run
 */
public record LoopLimits(int maxRounds, Duration maxDuration, long maxTokens, int maxRetries, Duration testTimeout) {

    public static final int DEFAULT_ROUNDS = 20;
    public static final long DEFAULT_TOKENS = 500_000;
    public static final int DEFAULT_RETRIES = 2;

    public LoopLimits {
        if (maxRounds < 1) {
            throw new IllegalArgumentException("maxRounds must be at least 1");
        }
        if (maxDuration == null || maxDuration.isZero() || maxDuration.isNegative()) {
            throw new IllegalArgumentException("maxDuration must be positive");
        }
        if (maxTokens < 1) {
            throw new IllegalArgumentException("maxTokens must be at least 1");
        }
        if (maxRetries < 0) {
            throw new IllegalArgumentException("maxRetries must not be negative");
        }
        if (testTimeout == null || testTimeout.isZero() || testTimeout.isNegative()) {
            throw new IllegalArgumentException("testTimeout must be positive");
        }
    }

    /** The default limits, with the time taken from the Stage form (a test run may use at most 10 minutes of it). */
    public static LoopLimits forStage(StageContract contract) {
        Duration total = Duration.ofMinutes(contract.timeLimitMinutes());
        Duration test = total.compareTo(Duration.ofMinutes(10)) > 0 ? Duration.ofMinutes(10) : total;
        return new LoopLimits(DEFAULT_ROUNDS, total, DEFAULT_TOKENS, DEFAULT_RETRIES, test);
    }
}
