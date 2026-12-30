package com.algebra.lusql.harness.agents;

import com.algebra.lusql.harness.contract.ModelTier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * A model with pre-written answers, for tests: instant, free and repeatable. It plays its script in
 * order. When the script runs out it repeats the answer set with {@link #thenRepeat}, or, if there
 * is none, fails with a fatal error so a test can never loop forever by accident.
 */
public final class FakeModel implements ModelAdapter {

    private sealed interface Entry permits Answer, Failure {
    }

    private record Answer(ModelReply reply) implements Entry {
    }

    private record Failure(ModelFailureException error) implements Entry {
    }

    private final Deque<Entry> script = new ArrayDeque<>();
    private final List<String> prompts = new ArrayList<>();
    private final List<ModelTier> tiers = new ArrayList<>();
    private ModelReply repeating;
    private Runnable beforeEachCall = () -> {
    };

    /** Adds an answer. Its size is estimated from the text. */
    public FakeModel reply(String text) {
        return reply(text, 0, Math.max(1, text.length() / 4));
    }

    /** Adds an answer with explicit token counts. */
    public FakeModel reply(String text, int inputTokens, int outputTokens) {
        script.add(new Answer(new ModelReply(text, inputTokens, outputTokens, 0.0)));
        return this;
    }

    /** Adds a failure that trying again may fix. */
    public FakeModel failRetriable(String message) {
        script.add(new Failure(ModelFailureException.retriable(message)));
        return this;
    }

    /** Adds a failure that trying again cannot fix. */
    public FakeModel failFatal(String message) {
        script.add(new Failure(ModelFailureException.fatal(message)));
        return this;
    }

    /** After the script is used up, keep giving this answer forever. */
    public FakeModel thenRepeat(String text) {
        this.repeating = new ModelReply(text, 0, Math.max(1, text.length() / 4), 0.0);
        return this;
    }

    /** Runs something before every call, for example to move a test clock forward. */
    public FakeModel beforeEachCall(Runnable action) {
        this.beforeEachCall = action;
        return this;
    }

    @Override
    public ModelReply ask(ModelTier tier, String prompt) throws ModelFailureException {
        prompts.add(prompt);
        tiers.add(tier);
        beforeEachCall.run();
        Entry next = script.poll();
        if (next == null) {
            if (repeating != null) {
                return repeating;
            }
            throw ModelFailureException.fatal("fake model: the script is used up");
        }
        return switch (next) {
            case Answer answer -> answer.reply();
            case Failure failure -> throw failure.error();
        };
    }

    /** Every prompt received, in order. */
    public List<String> prompts() {
        return List.copyOf(prompts);
    }

    /** The tier asked for in every call, in order. */
    public List<ModelTier> tiers() {
        return List.copyOf(tiers);
    }

    public int callCount() {
        return prompts.size();
    }
}
