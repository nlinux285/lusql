package com.algebra.lusql.harness.agents;

import com.algebra.lusql.harness.contract.ModelTier;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A model adapter that routes calls by a written routing policy.
 *
 * <p>When a call on one tier fails, this adapter tries the fallback tiers that the policy
 * lists for that tier, in order. After a failed attempt the caller can ask for escalation,
 * which retries once on the next stronger tier. Every switch of tier is written to a list
 * of notes.
 *
 * <p>This class is not thread safe: use one instance from one thread at a time.
 */
public final class RoutingModel implements ModelAdapter {

    private final ModelAdapter inner;
    private final RoutingPolicy policy;
    private final List<String> notes = new ArrayList<>();
    private ModelTier usedTier;

    /**
     * Creates a routing adapter.
     *
     * @param inner the model that really answers the calls, must not be null
     * @param policy the routing policy with fallback and escalation rules, must not be null
     */
    public RoutingModel(ModelAdapter inner, RoutingPolicy policy) {
        this.inner = Objects.requireNonNull(inner, "inner model must not be null");
        this.policy = Objects.requireNonNull(policy, "routing policy must not be null");
    }

    /**
     * Asks the inner model on the given tier and falls back to the policy's fallback tiers
     * in order when a call fails.
     *
     * @param tier the requested tier
     * @param prompt the prompt text
     * @return the first successful reply
     * @throws ModelFailureException the last failure when every tier failed, or the original
     *     failure when the tier has no fallbacks
     */
    @Override
    public ModelReply ask(ModelTier tier, String prompt) throws ModelFailureException {
        Objects.requireNonNull(tier, "tier must not be null");
        try {
            ModelReply reply = inner.ask(tier, prompt);
            usedTier = tier;
            return reply;
        } catch (ModelFailureException original) {
            ModelFailureException last = original;
            ModelTier failedTier = tier;
            for (ModelTier next : policy.fallbacks(tier)) {
                notes.add("tier " + failedTier.label() + " failed (" + last.getMessage()
                        + "); falling back to " + next.label());
                try {
                    ModelReply reply = inner.ask(next, prompt);
                    usedTier = next;
                    return reply;
                } catch (ModelFailureException failure) {
                    last = failure;
                    failedTier = next;
                }
            }
            throw last;
        }
    }

    /**
     * Retries after a failed attempt on the given tier. If the policy names a stronger tier,
     * the call goes there (one step only); otherwise the same tier is tried again. The
     * fallback rules of {@link #ask(ModelTier, String)} apply to the chosen tier.
     *
     * @param tier the tier on which the previous attempt failed
     * @param prompt the prompt text
     * @return the first successful reply
     * @throws ModelFailureException when the retry and all its fallbacks fail
     */
    public ModelReply askAfterFailedAttempt(ModelTier tier, String prompt) throws ModelFailureException {
        Objects.requireNonNull(tier, "tier must not be null");
        Optional<ModelTier> stronger = policy.escalate(tier);
        if (stronger.isPresent()) {
            notes.add("attempt failed on " + tier.label() + "; escalating to " + stronger.get().label());
            return ask(stronger.get(), prompt);
        }
        notes.add("attempt failed on " + tier.label() + "; no stronger tier exists, trying the same tier again");
        return ask(tier, prompt);
    }

    /**
     * Returns the notes about every tier switch, in order.
     *
     * @return an unmodifiable copy of the notes
     */
    public List<String> notes() {
        return List.copyOf(notes);
    }

    /**
     * Returns the tier that answered the most recent successful call.
     *
     * @return the tier, or null before any success
     */
    public ModelTier usedTier() {
        return usedTier;
    }
}
