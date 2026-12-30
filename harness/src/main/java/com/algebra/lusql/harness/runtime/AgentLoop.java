package com.algebra.lusql.harness.runtime;

import com.algebra.lusql.harness.agents.ModelAdapter;
import com.algebra.lusql.harness.agents.ModelFailureException;
import com.algebra.lusql.harness.agents.ModelReply;
import com.algebra.lusql.harness.contract.StageContract;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The model loop: ask the model what to do, do it, record what happened, repeat or stop.
 *
 * <p>It always ends, for one of the reasons in {@link RunOutcome}: the model said "done" (and the
 * controller's own check agreed or not), a limit was reached (rounds, time, tokens), a temporary
 * failure kept repeating, or something hopeless happened (an unreadable or forbidden answer, a model
 * error that cannot be fixed by retrying). It never trusts "done" by itself.
 */
public final class AgentLoop {

    static final int TEST_OUTPUT_TAIL_CHARS = 6_000;

    private final ModelAdapter model;
    private final ProjectFiles files;
    private final TestRunner tests;
    private final FinalStateCheck finalCheck;
    private final Clock clock;

    public AgentLoop(ModelAdapter model, ProjectFiles files, TestRunner tests, FinalStateCheck finalCheck,
            Clock clock) {
        this.model = model;
        this.files = files;
        this.tests = tests;
        this.finalCheck = finalCheck;
        this.clock = clock;
    }

    public LoopResult run(StageContract contract, LoopLimits limits) {
        Instant start = clock.instant();
        List<StepRecord> steps = new ArrayList<>();
        Set<String> written = new LinkedHashSet<>();
        long tokens = 0;
        double cost = 0;

        for (int round = 1; round <= limits.maxRounds(); round++) {
            if (timeIsUp(start, limits)) {
                return end(RunOutcome.STOPPED_MAX_TIME, "the time limit of " + minutes(limits) + " was reached",
                        steps, tokens, cost, start, written);
            }
            if (tokens >= limits.maxTokens()) {
                return end(RunOutcome.STOPPED_MAX_TOKENS, "the token limit of " + limits.maxTokens() + " was reached",
                        steps, tokens, cost, start, written);
            }

            String prompt = PromptBuilder.build(contract, steps);
            ModelReply reply = null;
            int retries = 0;
            while (reply == null) {
                try {
                    reply = model.ask(contract.model(), prompt);
                } catch (ModelFailureException e) {
                    if (!e.retriable()) {
                        return end(RunOutcome.FATAL_FAILURE, "the model failed and trying again cannot help: " + e.getMessage(),
                                steps, tokens, cost, start, written);
                    }
                    if (retries >= limits.maxRetries()) {
                        return end(RunOutcome.RETRIES_EXHAUSTED, "the model kept failing (" + (retries + 1)
                                + " tries in round " + round + "): " + e.getMessage(), steps, tokens, cost, start, written);
                    }
                    retries++;
                    if (timeIsUp(start, limits)) {
                        return end(RunOutcome.STOPPED_MAX_TIME, "the time limit of " + minutes(limits)
                                + " was reached while retrying", steps, tokens, cost, start, written);
                    }
                }
            }
            tokens += reply.totalTokens();
            cost += reply.costUsd();

            Action action;
            try {
                action = ActionParser.parse(reply.text());
            } catch (ActionException e) {
                steps.add(new StepRecord(round, "(answer not understood)", e.getMessage(), reply.totalTokens(), retries));
                return end(RunOutcome.FATAL_FAILURE, "the model's answer cannot be used: " + e.getMessage(),
                        steps, tokens, cost, start, written);
            }

            if (action instanceof Action.Done done) {
                Optional<String> problem = finalCheck.problem(Set.copyOf(written));
                steps.add(new StepRecord(round, action.describe(),
                        problem.map(p -> "controller check FAILED: " + p).orElse("controller check passed"),
                        reply.totalTokens(), retries));
                if (problem.isPresent()) {
                    return end(RunOutcome.FINAL_CHECK_FAILED, "the model said done, but " + problem.get(),
                            steps, tokens, cost, start, written);
                }
                return end(RunOutcome.COMPLETED, "the model said done and the controller's check passed: "
                        + done.summary(), steps, tokens, cost, start, written);
            }

            String observation;
            try {
                observation = execute(action, contract, limits, written);
            } catch (ActionException e) {
                steps.add(new StepRecord(round, action.describe(), "forbidden: " + e.getMessage(),
                        reply.totalTokens(), retries));
                return end(RunOutcome.FATAL_FAILURE, "the model asked for something forbidden: " + e.getMessage(),
                        steps, tokens, cost, start, written);
            }
            steps.add(new StepRecord(round, action.describe(), observation, reply.totalTokens(), retries));
        }
        return end(RunOutcome.STOPPED_MAX_ROUNDS, "no 'done' after " + limits.maxRounds() + " rounds",
                steps, tokens, cost, start, written);
    }

    private String execute(Action action, StageContract contract, LoopLimits limits, Set<String> written) {
        try {
            return switch (action) {
                case Action.ReadFile read -> files.read(read.path());
                case Action.WriteFile write -> {
                    String confirmation = files.write(write.path(), write.content());
                    written.add(write.path());
                    yield confirmation;
                }
                case Action.RunTest test -> runTest(contract, limits);
                case Action.Done done -> throw new IllegalStateException("done is handled by the loop");
            };
        } catch (IOException e) {
            return "error: " + e.getMessage();
        }
    }

    private String runTest(StageContract contract, LoopLimits limits) throws IOException {
        TestRunner.TestResult result = tests.run(contract.testCommand(), limits.testTimeout());
        String output = result.output();
        if (output.length() > TEST_OUTPUT_TAIL_CHARS) {
            output = "[start cut off]\n" + output.substring(output.length() - TEST_OUTPUT_TAIL_CHARS);
        }
        String head = result.timedOut()
                ? "the test command timed out after " + limits.testTimeout().toSeconds() + " seconds"
                : "test " + (result.passed() ? "PASSED" : "FAILED") + " (exit code " + result.exitCode() + ")";
        return head + "\n" + output;
    }

    private boolean timeIsUp(Instant start, LoopLimits limits) {
        return Duration.between(start, clock.instant()).compareTo(limits.maxDuration()) >= 0;
    }

    private static String minutes(LoopLimits limits) {
        long seconds = limits.maxDuration().toSeconds();
        return seconds % 60 == 0 ? (seconds / 60) + " minutes" : seconds + " seconds";
    }

    private LoopResult end(RunOutcome outcome, String message, List<StepRecord> steps, long tokens, double cost,
            Instant start, Set<String> written) {
        return new LoopResult(outcome, message, steps, tokens, cost, Duration.between(start, clock.instant()), written);
    }
}
