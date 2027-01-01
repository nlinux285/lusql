package com.algebra.lusql.harness.gate;

import com.algebra.lusql.harness.agents.ModelAdapter;
import com.algebra.lusql.harness.connect.GatewayFiles;
import com.algebra.lusql.harness.contract.StageContract;
import com.algebra.lusql.harness.gate.StageResult.AttemptRecord;
import com.algebra.lusql.harness.log.LogEntry;
import com.algebra.lusql.harness.log.LogWriter;
import com.algebra.lusql.harness.runtime.Action;
import com.algebra.lusql.harness.runtime.AgentLoop;
import com.algebra.lusql.harness.runtime.FileAccess;
import com.algebra.lusql.harness.runtime.FilesExistCheck;
import com.algebra.lusql.harness.runtime.FinalStateCheck;
import com.algebra.lusql.harness.runtime.LoopLimits;
import com.algebra.lusql.harness.runtime.LoopResult;
import com.algebra.lusql.harness.runtime.ProjectFiles;
import com.algebra.lusql.harness.runtime.RunOutcome;
import com.algebra.lusql.harness.runtime.StepRecord;
import com.algebra.lusql.harness.runtime.StopRunException;
import com.algebra.lusql.harness.runtime.TestRunner;
import com.algebra.lusql.harness.state.RunState;
import com.algebra.lusql.harness.state.RunStateStore;
import com.algebra.lusql.harness.state.RunStatus;
import com.algebra.lusql.harness.trace.TraceWriter;
import com.algebra.lusql.harness.trace.TraceWriter.Span;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Runs one Stage with "green or stop" enforced by code.
 *
 * <ol>
 *   <li><b>Write phase.</b> The owner agent writes the code and the new tests. It is not an attempt.</li>
 *   <li><b>Lock.</b> A fingerprint of every test file is saved in {@code state/run.json}.</li>
 *   <li><b>Gate.</b> If the green gate passes at once, no attempt is used.</li>
 *   <li><b>Fix attempts.</b> At most {@code maxAttempts} (from the Stage form, never more than 3). An attempt
 *       must change the code. An attempt whose code is word for word the same as an earlier state is counted
 *       and rejected without running the gate. The lock is checked before every test run; a broken lock stops
 *       the run at once and is not an attempt. The Stage's time limit counts from the start of the write
 *       phase; whichever limit comes first ends the Stage.</li>
 *   <li><b>Review.</b> When the gate is green, an independent reviewer judges the work. A "no" blocks done.</li>
 *   <li><b>Stop.</b> A green and approved Stage waits for the human's approval. Anything else is written to
 *       LOG.md as "stopped, here is what I tried" and is never marked done.</li>
 * </ol>
 *
 * <p>Everything that happens is also written to the trace (one line per action, children pointing at
 * their parent) when a trace writer is given.
 */
public final class BoundedFix {

    static final String WRITE_NOTE = "This is the WRITE PHASE. Write the code and also the tests for it. "
            + "Put every new test in a NEW test file. When this phase ends all tests and build scripts are LOCKED: "
            + "from then on you can never change them, and if you think a locked test is wrong you must use dispute_test.";

    private final Path root;
    private final ModelAdapter model;
    private final TestRunner shell;
    private final GateCommands commands;
    private final TestLock lock;
    private final RunStateStore stateStore;
    private final LogWriter log;
    private final DisputeStore disputes;
    private final Clock clock;
    private final FinalReview review;
    private final TraceWriter trace;

    public BoundedFix(Path root, ModelAdapter model, TestRunner shell, GateCommands commands, TestLock lock,
            RunStateStore stateStore, LogWriter log, DisputeStore disputes, Clock clock) {
        this(root, model, shell, commands, lock, stateStore, log, disputes, clock, FinalReview.NONE,
                TraceWriter.disabled());
    }

    public BoundedFix(Path root, ModelAdapter model, TestRunner shell, GateCommands commands, TestLock lock,
            RunStateStore stateStore, LogWriter log, DisputeStore disputes, Clock clock, FinalReview review,
            TraceWriter trace) {
        this.root = root;
        this.model = model;
        this.shell = shell;
        this.commands = commands;
        this.lock = lock;
        this.stateStore = stateStore;
        this.log = log;
        this.disputes = disputes;
        this.clock = clock;
        this.review = review;
        this.trace = trace;
    }

    public StageResult run(StageContract contract, LoopLimits limits) throws IOException {
        return run(contract, limits, null);
    }

    /**
     * @param parent the span that contains this run in the trace, or null to make this run the root
     */
    public StageResult run(StageContract contract, LoopLimits limits, Span parent) throws IOException {
        return new Run(contract, limits, parent).execute();
    }

    /** The state of one run, so that the steps do not need long parameter lists. */
    private final class Run {
        private final StageContract c;
        private final LoopLimits limits;
        private final Instant start = clock.instant();
        private final String phase;
        private final Duration budget;
        private final ProjectFiles files;
        private final FileAccess gatewayFiles;
        private final FinalStateCheck filesExist;
        private final List<AttemptRecord> attempts = new ArrayList<>();
        private final Set<String> written = new LinkedHashSet<>();
        private final Span top;
        private final boolean ownsTop;
        private Span current;
        private Map<String, String> fingerprints = Map.of();
        private int attemptsUsed;
        private LoopResult writeResult;
        private ReviewVerdict verdict;
        private String lastGateLine = "the gate was not run";

        Run(StageContract c, LoopLimits limits, Span parent) throws IOException {
            this.c = c;
            this.limits = limits;
            this.phase = c.id().substring(0, c.id().indexOf('.'));
            this.budget = Duration.ofMinutes(c.timeLimitMinutes());
            this.files = new ProjectFiles(root, c.allowedFiles());
            this.gatewayFiles = GatewayFiles.forContract(root, c, com.algebra.lusql.harness.agents.AgentRegistry.toolsFor(root, c.agent()));
            this.filesExist = new FilesExistCheck(files);
            this.ownsTop = parent == null;
            this.top = parent != null ? parent : trace.open(null, "stage", c.agent(), c.model().label());
        }

        StageResult execute() throws IOException {
            save(RunStatus.RUNNING);

            // 1. Write phase (not an attempt).
            current = trace.open(top, "write_phase", c.agent(), c.model().label());
            writeResult = AgentLoop.retryingBadAnswers(model, gatewayFiles, new FixedCommandRunner(shell, c.testCommand()), filesExist, clock).run(c, capped(), WRITE_NOTE);
            traceSteps(current, writeResult);
            written.addAll(writeResult.filesWritten());
            if (writeResult.outcome() == RunOutcome.BLOCKED) {
                return end(StageOutcome.STOPPED_BLOCKED, writeResult.message(), RunStatus.STOPPED);
            }
            if (writeResult.outcome() == RunOutcome.TEST_DISPUTE) {
                return disputed(writeResult.dispute());
            }
            if (!writeResult.outcome().isSuccess()) {
                return end(StageOutcome.STOPPED_WRITE_PHASE, "the write phase did not finish: " + writeResult.message(),
                        RunStatus.STOPPED);
            }
            closeCurrent("write phase finished: " + writeResult.message());
            Set<String> seen = new HashSet<>();
            seen.add(ProjectSnapshot.hash(root, c.allowedFiles()));

            // 2. Lock the tests.
            fingerprints = lock.fingerprints(root);
            save(RunStatus.RUNNING);
            trace.event(top, "lock", "controller", "none", fingerprints.size() + " test files locked", 0, 0, 0);
            TestLockGuard guard = new TestLockGuard(lock, root, fingerprints, locked -> {
                fingerprints = locked;
                save(RunStatus.RUNNING);
            });
            GreenGate gate = new GreenGate(shell, commands, guard, filesExist, limits.testTimeout());

            try {
                // 3. First gate run.
                GateResult first = gateRun(gate, top);
                lastGateLine = first.summary();
                if (first.green()) {
                    return green("the gate was green on the first run, so no fix attempt was used", first);
                }

                // 4. Fix attempts.
                for (int k = 1; k <= c.maxAttempts(); k++) {
                    if (timeIsUp()) {
                        return end(StageOutcome.STOPPED_TIME, "the Stage's time limit of " + c.timeLimitMinutes()
                                + " minutes ran out", RunStatus.STOPPED);
                    }
                    guard.verify();
                    current = trace.open(top, "attempt", c.agent(), c.model().label());
                    LoopResult fix = AgentLoop.retryingBadAnswers(model, gatewayFiles, new LockedTestRunner(new FixedCommandRunner(shell, c.testCommand()), guard), filesExist, clock)
                            .run(c, capped(), fixNote(k));
                    traceSteps(current, fix);
                    written.addAll(fix.filesWritten());
                    switch (fix.outcome()) {
                        case TEST_LOCK_VIOLATED -> {
                            return end(StageOutcome.STOPPED_TEST_LOCK, fix.message(), RunStatus.STOPPED);
                        }
                        case BLOCKED -> {
                            return end(StageOutcome.STOPPED_BLOCKED, fix.message(), RunStatus.STOPPED);
                        }
                        case TEST_DISPUTE -> {
                            return disputed(fix.dispute());
                        }
                        case FATAL_FAILURE, RETRIES_EXHAUSTED -> {
                            return end(StageOutcome.STOPPED_MODEL_FAILURE, fix.message(), RunStatus.STOPPED);
                        }
                        default -> {
                        }
                    }
                    guard.verify();
                    attemptsUsed = k;
                    save(RunStatus.RUNNING);

                    if (!seen.add(ProjectSnapshot.hash(root, c.allowedFiles()))) {
                        String verdictText = "not different: the code is word for word the same as an earlier "
                                + "state, so this attempt was rejected and the gate was not run";
                        attempts.add(new AttemptRecord(k, verdictText));
                        closeCurrent("attempt " + k + ": " + verdictText);
                        continue;
                    }
                    if (timeIsUp()) {
                        attempts.add(new AttemptRecord(k, "the time limit ran out before the gate could run"));
                        return end(StageOutcome.STOPPED_TIME, "the Stage's time limit of " + c.timeLimitMinutes()
                                + " minutes ran out", RunStatus.STOPPED);
                    }
                    GateResult result = gateRun(gate, current);
                    lastGateLine = result.summary();
                    attempts.add(new AttemptRecord(k, result.summary()));
                    closeCurrent("attempt " + k + ": " + result.summary());
                    if (result.green()) {
                        return green("the gate turned green in fix attempt " + k, result);
                    }
                }
                return end(StageOutcome.STOPPED_ATTEMPTS_USED, c.maxAttempts() + " different fix attempts were used and the gate "
                        + "is still red. " + lastGateLine, RunStatus.STOPPED);
            } catch (StopRunException e) {
                return end(StageOutcome.STOPPED_TEST_LOCK, e.getMessage(), RunStatus.STOPPED);
            }
        }

        /** The gate is green: an independent reviewer judges the work, and a "no" blocks done. */
        private StageResult green(String message, GateResult gate) throws IOException {
            Instant began = clock.instant();
            verdict = review.review(c, written, gate);
            trace.event(top, "review", "reviewer", review.modelLabel(),
                    (verdict.approved() ? "yes: " : "no: ") + verdict.reason(), verdict.tokens(), verdict.costUsd(),
                    Duration.between(began, clock.instant()).toMillis());
            if (!verdict.approved()) {
                return end(StageOutcome.STOPPED_REVIEW_REJECTED, "the independent reviewer said NO: " + verdict.reason(),
                        RunStatus.STOPPED);
            }
            return end(StageOutcome.GREEN, message + ". The independent reviewer said yes: " + verdict.reason(),
                    RunStatus.WAITING_FOR_APPROVAL);
        }

        private GateResult gateRun(GreenGate gate, Span parent) throws IOException {
            Instant began = clock.instant();
            GateResult result = gate.run(c, written);
            trace.event(parent, "gate", "controller", "none", result.summary(), 0, 0,
                    Duration.between(began, clock.instant()).toMillis());
            return result;
        }

        private void traceSteps(Span parent, LoopResult loop) {
            for (StepRecord step : loop.steps()) {
                String tool = step.action().split("[ :(]")[0];
                if (tool.isEmpty()) {
                    tool = "answer";
                }
                trace.event(parent, tool, c.agent(), c.model().label(), step.observation(), step.tokens(), step.costUsd(),
                        step.millis());
            }
        }

        private void closeCurrent(String result) {
            if (current != null) {
                current.close(result);
                current = null;
            }
        }

        private StageResult disputed(Action.DisputeTest dispute) throws IOException {
            DisputeNote note = new DisputeNote(c.id(), dispute.test(), dispute.reason(), clock.instant());
            disputes.save(note);
            return end(StageOutcome.STOPPED_DISPUTE, "the agent disputes the test '" + dispute.test() + "': "
                    + dispute.reason(), RunStatus.WAITING_FOR_APPROVAL, note);
        }

        private StageResult end(StageOutcome outcome, String message, RunStatus status) throws IOException {
            return end(outcome, message, status, null);
        }

        private StageResult end(StageOutcome outcome, String message, RunStatus status, DisputeNote note)
                throws IOException {
            closeCurrent(outcome + ": " + message);
            if (ownsTop) {
                top.close(outcome + ": " + message);
            }
            save(status);
            StageResult result = new StageResult(outcome, message, attemptsUsed, attempts, writeResult,
                    Duration.between(start, clock.instant()), note, verdict, written);
            log.append(logEntry(result));
            return result;
        }

        private LogEntry logEntry(StageResult result) {
            StringBuilder action = new StringBuilder();
            action.append(result.outcome().isGreen() ? "Gated run finished GREEN. " : "Gated run STOPPED (" + result.outcome() + "). ");
            action.append(result.message());
            for (AttemptRecord attempt : result.attempts()) {
                action.append("\nAttempt ").append(attempt.number()).append(": ").append(attempt.verdict());
            }
            String decisions = switch (result.outcome()) {
                case GREEN -> "The Stage is NOT approved yet: waiting for the human (--approve " + c.id() + ").";
                case STOPPED_DISPUTE -> "Waiting for the human to decide the test dispute (--accept-dispute or --keep-test "
                        + c.id() + ").";
                default -> "The Stage is NOT done. The human must decide how to continue.";
            };
            return new LogEntry(c.id(), c.agent() + " / " + c.model().label(), action.toString(),
                    new ArrayList<>(written), lastGateLine, attemptsUsed, decisions);
        }

        private void save(RunStatus status) throws IOException {
            stateStore.save(new RunState(phase, c.id(), attemptsUsed, status, fingerprints, clock.instant()));
        }

        private boolean timeIsUp() {
            return Duration.between(start, clock.instant()).compareTo(budget) >= 0;
        }

        /** The loop limits, with the time shortened to what is left of the Stage's time budget. */
        private LoopLimits capped() {
            Duration remaining = budget.minus(Duration.between(start, clock.instant()));
            if (remaining.isNegative() || remaining.isZero()) {
                remaining = Duration.ofMillis(1);
            }
            Duration time = remaining.compareTo(limits.maxDuration()) < 0 ? remaining : limits.maxDuration();
            return new LoopLimits(limits.maxRounds(), time, limits.maxTokens(), limits.maxRetries(), limits.testTimeout());
        }

        private String fixNote(int number) {
            StringBuilder note = new StringBuilder();
            note.append("This is FIX ATTEMPT ").append(number).append(" of ").append(c.maxAttempts()).append(". ");
            note.append("The write phase is over and every test and build script is LOCKED: never edit, delete or disable ")
                    .append("one. Change the CODE. If you think a test is wrong, use dispute_test instead.\n");
            note.append("An attempt that changes nothing, or brings the code back to an earlier state, still counts and is rejected.\n");
            note.append("The gate failed like this: ").append(lastGateLine).append('\n');
            for (AttemptRecord attempt : attempts) {
                note.append("Attempt ").append(attempt.number()).append(" result: ").append(attempt.verdict()).append('\n');
            }
            return note.toString();
        }
    }
}
