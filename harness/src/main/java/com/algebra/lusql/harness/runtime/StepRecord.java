package com.algebra.lusql.harness.runtime;

/**
 * One round of the loop, kept for the prompt history and (later) the trace.
 *
 * @param round       1, 2, 3, ...
 * @param action      a short description of what the model asked for, or what was wrong with its answer
 * @param observation what the controller saw when it did it
 * @param tokens      tokens used by the model call of this round
 * @param retries     how many temporary failures were retried before the answer came
 * @param costUsd     cost of the model call of this round in US dollars
 * @param millis      how long the round took in milliseconds (model call and action)
 */
public record StepRecord(int round, String action, String observation, int tokens, int retries, double costUsd,
        long millis) {
}
