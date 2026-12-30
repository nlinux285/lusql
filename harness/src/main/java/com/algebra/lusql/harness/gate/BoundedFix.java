package com.algebra.lusql.harness.gate;

import com.algebra.lusql.harness.agents.ModelAdapter;
import com.algebra.lusql.harness.contract.StageContract;
import com.algebra.lusql.harness.gate.StageResult.AttemptRecord;
import com.algebra.lusql.harness.log.LogEntry;
import com.algebra.lusql.harness.log.LogWriter;
import com.algebra.lusql.harness.runtime.Action;
import com.algebra.lusql.harness.runtime.AgentLoop;
import com.algebra.lusql.harness.runtime.FilesExistCheck;
import com.algebra.lusql.harness.runtime.FinalStateCheck;
import com.algebra.lusql.harness.runtime.LoopLimits;
import com.algebra.lusql.harness.runtime.LoopResult;
import com.algebra.lusql.harness.runtime.ProjectFiles;
import com.algebra.lusql.harness.runtime.RunOutcome;
import com.algebra.lusql.harness.runtime.StopRunException;
import com.algebra.lusql.harness.runtime.TestRunner;
import com.algebra.lusql.harness.state.RunState;
import com.algebra.lusql.harness.state.RunStateStore;
import com.algebra.lusql.harness.state.RunStatus;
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
 *   <li><b>Stop.</b> A green Stage waits for the human's approval. Anything else is written to LOG.md as
 *       "stopped, here is what I tried" and is never marked done.</li>
 * </ol>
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

    public BoundedFix(Path root, ModelAdapter model, TestRunner shell, GateCommands commands, TestLock lock,
            RunStateStore stateStore, LogWriter log, DisputeStore disputes, Clock clock) {
        this.root = root;
        this.model = model;
        this.shell = shell;
        this.commands = commands;
        this.lock = lock;
        this.stateStore = stateStore;
        this.log = log;
        this.disputes = disputes;
        this.clock = clock;
    }

    public StageResult run(StageContract contract, LoopLimits limits) throws IOException {
        return new Run(contract, limits).execute();
    }

    /** The state of one run, so that the steps do not need long parameter lists. */
    private final class Run {
        private final StageContract c;
        private final LoopLimits limits;
        private final Instant start = clock.instant();
        private final String phase;
        private final Duration budget;
        private final ProjectFiles files;
        private final FinalStateCheck filesExist;
        private final List<AttemptRecord> attempts = new ArrayList<>();
        private final Set<String> written = new LinkedHashSet<>();
        private Map<String, String> fingerprints = Map.of();
        private int attemptsUsed;
        private LoopResult writeResult;
        private String lastGateLine = "the gate was not run";

        Run(StageContract c, LoopLimits limits) throws IOException {
            this.c = c;
            this.limits = limits;
            this.phase = c.id().substring(0, c.id().indexOf('.'));
            this.budget = Duration.ofMinutes(c.timeLimitMinutes());
            this.files = new ProjectFiles(root, c.allowedFiles());
            this.filesExist = new FilesExistCheck(files);
        }

        StageResult execute() throws IOException {
            save(RunStatus.RUNNING);

            // 1. Write phase (not an attempt).
            writeResult = new AgentLoop(model, files, shell, filesExist, clock).run(c, capped(), WRITE_NOTE);
            written.addAll(writeResult.filesWritten());
            if (writeResult.outcome() == RunOutcome.TEST_DISPUTE) {
                return disputed(writeResult.dispute());
            }
            if (!writeResult.outcome().isSuccess()) {
                return end(StageOutcome.STOPPED_WRITE_PHASE, "the write phase did not finish: " + writeResult.message(),
                        RunStatus.STOPPED);
            }
            Set<String> seen = new HashSet<>();
            seen.add(ProjectSnapshot.hash(root, c.allowedFiles()));

            // 2. Lock the tests.
            fingerprints = lock.fingerprints(root);
            save(RunStatus.RUNNING);
            TestLockGuard guard = new TestLockGuard(lock, root, fingerprints, locked -> {
                fingerprints = locked;
                save(RunStatus.RUNNING);
            });
            GreenGate gate = new GreenGate(shell, commands, guard, filesExist, limits.testTimeout());

            try {
                // 3. First gate run.
                GateResult first = gate.run(c, written);
                lastGateLine = first.summary();
                if (first.green()) {
                    return end(StageOutcome.GREEN, "the gate was green on the first run, so no fix attempt was used",
                            RunStatus.WAITING_FOR_APPROVAL);
                }

                // 4. Fix attempts.
                for (int k = 1; k <= c.maxAttempts(); k++) {
                    if (timeIsUp()) {
                        return end(StageOutcome.STOPPED_TIME, "the Stage's time limit of " + c.timeLimitMinutes()
                                + " minutes ran out", RunStatus.STOPPED);
                    }
                    guard.verify();
                    LoopResult fix = new AgentLoop(model, files, new LockedTestRunner(shell, guard), filesExist, clock)
                            .run(c, capped(), fixNote(k));
                    written.addAll(fix.filesWritten());
                    switch (fix.outcome()) {
                        case TEST_LOCK_VIOLATED -> {
                            return end(StageOutcome.STOPPED_TEST_LOCK, fix.message(), RunStatus.STOPPED);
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
                        attempts.add(new AttemptRecord(k, "not different: the code is word for word the same as an earlier "
                                + "state, so this attempt was rejected and the gate was not run"));
                        continue;
                    }
                    if (timeIsUp()) {
                        attempts.add(new AttemptRecord(k, "the time limit ran out before the gate could run"));
                        return end(StageOutcome.STOPPED_TIME, "the Stage's time limit of " + c.timeLimitMinutes()
                                + " minutes ran out", RunStatus.STOPPED);
                    }
                    GateResult result = gate.run(c, written);
                    lastGateLine = result.summary();
                    attempts.add(new AttemptRecord(k, result.summary()));
                    if (result.green()) {
                        return end(StageOutcome.GREEN, "the gate turned green in fix attempt " + k,
                                RunStatus.WAITING_FOR_APPROVAL);
                    }
                }
                return end(StageOutcome.STOPPED_ATTEMPTS_USED, c.maxAttempts() + " different fix attempts were used and the gate "
                        + "is still red. " + lastGateLine, RunStatus.STOPPED);
            } catch (StopRunException e) {
                return end(StageOutcome.STOPPED_TEST_LOCK, e.getMessage(), RunStatus.STOPPED);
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
            save(status);
            StageResult result = new StageResult(outcome, message, attemptsUsed, attempts, writeResult,
                    Duration.between(start, clock.instant()), note);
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
