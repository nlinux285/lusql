package com.algebra.lusql.harness.agents;

/**
 * One answer from a model.
 *
 * @param text         the answer text
 * @param inputTokens  tokens read by the model (a token is a small chunk of text, about 3/4 of a word)
 * @param outputTokens tokens written by the model
 * @param costUsd      cost of the call in US dollars (0 if unknown)
 */
public record ModelReply(String text, int inputTokens, int outputTokens, double costUsd) {

    public ModelReply {
        if (text == null) {
            throw new IllegalArgumentException("text must not be null");
        }
        if (inputTokens < 0 || outputTokens < 0 || costUsd < 0) {
            throw new IllegalArgumentException("token counts and cost must not be negative");
        }
    }

    public int totalTokens() {
        return inputTokens + outputTokens;
    }
}
