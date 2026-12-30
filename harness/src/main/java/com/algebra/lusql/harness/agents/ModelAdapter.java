package com.algebra.lusql.harness.agents;

import com.algebra.lusql.harness.contract.ModelTier;

/**
 * The plug between the controller and an AI: text in, answer out. The controller only knows this
 * interface, so a scripted {@link FakeModel} (tests) and {@link ClaudeCliModel} (real runs) can be
 * swapped without changing the loop.
 */
public interface ModelAdapter {

    /**
     * Sends one prompt and returns the answer.
     *
     * @param tier   how strong a model the Stage asked for
     * @param prompt the complete text to send (the AI keeps no memory between calls)
     * @throws ModelFailureException when no answer could be obtained; says whether trying again may help
     */
    ModelReply ask(ModelTier tier, String prompt) throws ModelFailureException;
}
