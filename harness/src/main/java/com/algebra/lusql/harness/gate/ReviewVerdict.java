package com.algebra.lusql.harness.gate;

/**
 * The verdict of the independent reviewer.
 *
 * @param approved true only if the reviewer said "yes"
 * @param reason   the reviewer's reason in one or two sentences (also filled when the reviewer could not answer)
 * @param tokens   tokens the review used
 * @param costUsd  cost of the review in US dollars
 */
public record ReviewVerdict(boolean approved, String reason, long tokens, double costUsd) {

    public ReviewVerdict {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("a verdict needs a reason");
        }
    }
}
