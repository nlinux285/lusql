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
 * failure kept repeating, something hopeless happened (an unreadable or forbidden answer, a model
 * error that cannot be fixed by retrying), another part of the controller stopped the run on purpose
 * (see {@link StopRunException}, used by the test lock), or the model filed a test dispute. It never
 * trusts "done" by itself.
 */
public final class AgentLoop {

    static final int TEST_OUTPUT_TAIL_CHARS = 6_000;
    /** How many unreadable answers in a row are forgiven when retrying is switched on. */
    static final int MAX_BAD_ANSWERS_IN_A_ROW = 2;

    private final ModelAdapter model;
    private final FileAccess files;
    private final TestRunner tests;
    private final FinalStateCheck finalCheck;
    private final Clock clock;
    private boolean retryBadAnswers;

    public AgentLoop(ModelAdapter model, FileAccess files, TestRunner tests, FinalStateCheck finalCheck,
            Clock clock) {
        this.model = model;
        this.files = files;
        this.tests = tests;
        this.finalCheck = finalCheck;
        this.clock = clock;
    }

    /**
     * The same loop, but an answer that cannot be read is answered with a short reminder and asked again
     * (at most twice in a row; every retry uses one round). Used by real runs.
     */
    public static AgentLoop retryingBadAnswers(ModelAdapter model, FileAccess files, TestRunner tests,
            FinalStateCheck finalCheck, Clock clock) {
        AgentLoop loop = new AgentLoop(model, files, tests, finalCheck, clock);
        loop.retryBadAnswers = true;
        return loop;
    }

    public LoopResult run(StageContract contract, LoopLimits limits) {
        return run(contract, limits, "");
    }

    /**
     * @param extraInstructions more text for every prompt of this run (for example "this is fix attempt 2"),
     *                          or an empty string
     */
    public LoopResult run(StageContract contract, LoopLimits limits, String extraInstructions) {
        Instant start = clock.instant();
        List<StepRecord> steps = new ArrayList<>();
        Set<String> written = new LinkedHashSet<>();
        long tokens = 0;
        double cost = 0;
        int badAnswersInARow = 0;

        for (int round = 1; round <= limits.maxRounds(); round++) {
            Instant roundStart = clock.instant();
            if (timeIsUp(start, limits)) {
                return end(RunOutcome.STOPPED_MAX_TIME, "the time limit of " + minutes(limits) + " was reached",
                        steps, tokens, cost, start, written, null);
            }
            if (tokens >= limits.maxTokens()) {
                return end(RunOutcome.STOPPED_MAX_TOKENS, "the token limit of " + limits.maxTokens() + " was reached",
                        steps, tokens, cost, start, written, null);
            }

            String prompt = PromptBuilder.build(contract, steps, extraInstructions);
            ModelReply reply = null;
            int retries = 0;
            while (reply == null) {
                try {
                    reply = model.ask(contract.model(), prompt);
                } catch (ModelFailureException e) {
                    if (!e.retriable()) {
                        return end(RunOutcome.FATAL_FAILURE, "the model failed and trying again cannot help: " + e.getMessage(),
                                steps, tokens, cost, start, written, null);
                    }
                    if (retries >= limits.maxRetries()) {
                        return end(RunOutcome.RETRIES_EXHAUSTED, "the model kept failing (" + (retries + 1)
                                + " tries in round " + round + "): " + e.getMessage(), steps, tokens, cost, start, written, null);
                    }
                    retries++;
                    if (timeIsUp(start, limits)) {
                        return end(RunOutcome.STOPPED_MAX_TIME, "the time limit of " + minutes(limits)
                                + " was reached while retrying", steps, tokens, cost, start, written, null);
                    }
                }
            }
            tokens += reply.totalTokens();
            cost += reply.costUsd();

            Action action;
            try {
                action = ActionParser.parse(reply.text());
            } catch (ActionException e) {
                boolean forgive = retryBadAnswers && badAnswersInARow < MAX_BAD_ANSWERS_IN_A_ROW;
                String note = forgive ? e.getMessage() + ". Reminder: answer with exactly ONE JSON action and nothing else; your reply must start with { and end with }." : e.getMessage();
                steps.add(new StepRecord(round, "(answer not understood)", note, reply.totalTokens(), retries, reply.costUsd(), took(roundStart)));
                if (forgive) {
                    badAnswersInARow++;
                    continue;
                }
                return end(RunOutcome.FATAL_FAILURE, "the model's answer cannot be used: " + e.getMessage(),
                        steps, tokens, cost, start, written, null);
            }

            badAnswersInARow = 0;

            if (action instanceof Action.Blocked blocked) {
                steps.add(new StepRecord(round, action.describe(), "blocked: the run stops and the reason is reported to the human", reply.totalTokens(), retries, reply.costUsd(), took(roundStart)));
                return end(RunOutcome.BLOCKED, "the model says it is blocked: " + blocked.reason(), steps, tokens, cost, start, written, null);
            }

            if (action instanceof Action.DisputeTest dispute) {
                steps.add(new StepRecord(round, action.describe(), "test dispute filed; the run stops and waits for the human",
                        reply.totalTokens(), retries, reply.costUsd(), took(roundStart)));
                return end(RunOutcome.TEST_DISPUTE, "the model disputes the test '" + dispute.test() + "': "
                        + dispute.reason(), steps, tokens, cost, start, written, dispute);
            }

            if (action instanceof Action.Done done) {
                Optional<String> problem;
                try {
                    problem = finalCheck.problem(Set.copyOf(written));
                } catch (StopRunException e) {
                    steps.add(new StepRecord(round, action.describe(), "stopped: " + e.getMessage(), reply.totalTokens(), retries, reply.costUsd(), took(roundStart)));
                    return end(e.outcome(), e.getMessage(), steps, tokens, cost, start, written, null);
                }
                steps.add(new StepRecord(round, action.describe(),
                        problem.map(p -> "controller check FAILED: " + p).orElse("controller check passed"),
                        reply.totalTokens(), retries, reply.costUsd(), took(roundStart)));
                if (problem.isPresent()) {
                    return end(RunOutcome.FINAL_CHECK_FAILED, "the model said done, but " + problem.get(),
                            steps, tokens, cost, start, written, null);
                }
                return end(RunOutcome.COMPLETED, "the model said done and the controller's check passed: "
                        + done.summary(), steps, tokens, cost, start, written, null);
            }

            String observation;
            try {
                observation = execute(action, contract, limits, written);
            } catch (ActionException e) {
                steps.add(new StepRecord(round, action.describe(), "forbidden: " + e.getMessage(),
                        reply.totalTokens(), retries, reply.costUsd(), took(roundStart)));
                return end(RunOutcome.FATAL_FAILURE, "the model asked for something forbidden: " + e.getMessage(),
                        steps, tokens, cost, start, written, null);
            } catch (StopRunException e) {
                steps.add(new StepRecord(round, action.describe(), "stopped: " + e.getMessage(), reply.totalTokens(), retries, reply.costUsd(), took(roundStart)));
                return end(e.outcome(), e.getMessage(), steps, tokens, cost, start, written, null);
            }
            steps.add(new StepRecord(round, action.describe(), observation, reply.totalTokens(), retries, reply.costUsd(), took(roundStart)));
        }
        return end(RunOutcome.STOPPED_MAX_ROUNDS, "no 'done' after " + limits.maxRounds() + " rounds",
                steps, tokens, cost, start, written, null);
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
                case Action.EditFile edit -> {
                    String confirmation = files.edit(edit.path(), edit.oldText(), edit.newText());
                    if (!confirmation.startsWith("error:")) {
                        written.add(edit.path());
                    }
                    yield confirmation;
                }
                case Action.RunTest test -> runTest(contract, limits);
                case Action.DisputeTest dispute -> throw new IllegalStateException("a dispute is handled by the loop");
                case Action.Done done -> throw new IllegalStateException("done is handled by the loop");
                case Action.Blocked blocked -> throw new IllegalStateException("blocked is handled by the loop");
            };
        } catch (IOException e) {
            return "error: " + e.getMessage();
        }
    }

    private String runTest(StageContract contract, LoopLimits limits) throws IOException {
        String command = contract.testCommand();
        files.checkRunTest(command);
        TestRunner.TestResult result = tests.run(command, limits.testTimeout());
        String output = result.output();
        if (output.length() > TEST_OUTPUT_TAIL_CHARS) {
            output = "[start cut off]\n" + output.substring(output.length() - TEST_OUTPUT_TAIL_CHARS);
        }
        String head = result.timedOut()
                ? "the test command timed out after " + limits.testTimeout().toSeconds() + " seconds"
                : "test " + (result.passed() ? "PASSED" : "FAILED") + " (exit code " + result.exitCode() + ")";
        return head + "\n" + output + "\ncommand run: " + command;
    }

    private long took(Instant roundStart) {
        return Duration.between(roundStart, clock.instant()).toMillis();
    }

    private boolean timeIsUp(Instant start, LoopLimits limits) {
        return Duration.between(start, clock.instant()).compareTo(limits.maxDuration()) >= 0;
    }

    private static String minutes(LoopLimits limits) {
        long seconds = limits.maxDuration().toSeconds();
        return seconds % 60 == 0 ? (seconds / 60) + " minutes" : seconds + " seconds";
    }

    private LoopResult end(RunOutcome outcome, String message, List<StepRecord> steps, long tokens, double cost,
            Instant start, Set<String> written, Action.DisputeTest dispute) {
        return new LoopResult(outcome, message, steps, tokens, cost, Duration.between(start, clock.instant()), written,
                dispute);
    }
}
