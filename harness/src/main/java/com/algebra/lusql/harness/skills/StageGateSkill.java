package com.algebra.lusql.harness.skills;

import com.algebra.lusql.harness.contract.StageContract;
import com.algebra.lusql.harness.gate.GateCommands;
import com.algebra.lusql.harness.log.LogEntry;
import com.algebra.lusql.harness.log.LogWriter;
import com.algebra.lusql.harness.plan.PlanFile;
import com.algebra.lusql.harness.plan.Status;
import com.algebra.lusql.harness.policy.SecretRedactor;
import com.algebra.lusql.harness.runtime.TestRunner;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The reusable stage-gate skill. It runs the test command of one Stage and then the whole
 * test set. When both pass it marks every Task of the Stage done in PLAN.md and writes one
 * LOG.md entry. Running it again changes nothing. When a test fails it writes a notice file
 * with recovery notes and logs nothing.
 */
public final class StageGateSkill {

    /** The name of the skill, as used on the command line. */
    public static final String NAME = "stage-gate";

    /** The version of the skill; it matches SKILL.md and CHANGELOG.md. */
    public static final String VERSION = "1.0.0";

    private static final Pattern STAGE_ID = Pattern.compile("P[0-9]+[.][A-Z][0-9]+");
    private static final Duration TIME_LIMIT = Duration.ofMinutes(30);
    private static final int TAIL_LENGTH = 1500;

    /** The possible outcomes of one run of the skill. */
    public enum Outcome { LOGGED, ALREADY_LOGGED, FAILED }

    /**
     * The result of one run of the skill.
     *
     * @param outcome what happened
     * @param message a short text for a person to read
     */
    public record Result(Outcome outcome, String message) {
        /** Returns true unless the outcome is FAILED. */
        public boolean ok() {
            return outcome != Outcome.FAILED;
        }
    }

    private final Path root;
    private final TestRunner shell;
    private final GateCommands commands;
    private final PlanFile plan;
    private final LogWriter log;
    private final Clock clock;

    /**
     * Creates the skill.
     *
     * @param root the project folder
     * @param shell runs test commands
     * @param commands the compile and whole-test-set commands
     * @param plan the PLAN.md file
     * @param log the writer for LOG.md
     * @param clock the clock used for the notice file
     */
    public StageGateSkill(Path root, TestRunner shell, GateCommands commands, PlanFile plan, LogWriter log, Clock clock) {
        this.root = Objects.requireNonNull(root, "root");
        this.shell = Objects.requireNonNull(shell, "shell");
        this.commands = Objects.requireNonNull(commands, "commands");
        this.plan = Objects.requireNonNull(plan, "plan");
        this.log = Objects.requireNonNull(log, "log");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Runs the skill for one Stage. A bad id or a bad Stage form gives a FAILED result
     * instead of an exception.
     *
     * @param stageId the Stage id, for example P4.S1
     * @return the result of the run
     * @throws IOException when a file cannot be read or written
     */
    public Result run(String stageId) throws IOException {
        if (stageId == null || !STAGE_ID.matcher(stageId).matches()) {
            return new Result(Outcome.FAILED, "not a Stage ID: " + stageId);
        }
        Path contractFile = root.resolve("contracts").resolve(stageId + ".json");
        if (!Files.isRegularFile(contractFile)) {
            return fail(stageId, "no valid Stage form for " + stageId + ": file contracts/" + stageId + ".json is missing");
        }
        StageContract contract;
        try {
            contract = StageContract.load(contractFile);
        } catch (RuntimeException | IOException e) {
            String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            return fail(stageId, "no valid Stage form for " + stageId + ": " + reason);
        }
        List<String> tasks = stageTasks(stageId);
        if (!plan.stageIds().contains(stageId) || tasks.isEmpty()) {
            return fail(stageId, "Stage " + stageId + " has no Tasks in PLAN.md");
        }
        TestRunner.TestResult stageTest = shell.run(contract.testCommand(), TIME_LIMIT);
        if (stageTest.timedOut() || !stageTest.passed()) {
            return fail(stageId, failure("stage test", stageTest));
        }
        TestRunner.TestResult allTests = shell.run(commands.allTests(), TIME_LIMIT);
        if (allTests.timedOut() || !allTests.passed()) {
            return fail(stageId, failure("all tests", allTests));
        }
        int count = 0;
        for (String taskId : tasks) {
            if (plan.taskStatus(taskId) != Status.DONE) {
                plan.setTaskStatus(taskId, Status.DONE);
                count++;
            }
        }
        Result result;
        if (alreadyLogged(stageId)) {
            result = new Result(Outcome.ALREADY_LOGGED,
                    "stage-gate passed for " + stageId + "; already logged, nothing was added");
        } else {
            log.append(new LogEntry(stageId + " (stage-gate)", "stage-gate skill v" + VERSION,
                    "Ran the Stage test and the whole test set: both passed. Marked " + count
                            + " Task(s) done in PLAN.md.",
                    List.of("PLAN.md"),
                    contract.testCommand() + " ; " + commands.allTests() + " - passed", 0, "none"));
            result = new Result(Outcome.LOGGED,
                    "stage-gate passed for " + stageId + "; " + count + " Task(s) marked done; LOG entry written");
        }
        Files.deleteIfExists(noticeFile(stageId));
        return result;
    }

    /** Returns the Task ids in PLAN.md that belong to the given Stage. */
    private List<String> stageTasks(String stageId) throws IOException {
        String prefix = stageId + ".T";
        List<String> result = new ArrayList<>();
        for (String taskId : plan.taskIds()) {
            if (taskId.startsWith(prefix) && !result.contains(taskId)) {
                result.add(taskId);
            }
        }
        return result;
    }

    /** Returns true when LOG.md already has a stage-gate entry for the given Stage. */
    private boolean alreadyLogged(String stageId) throws IOException {
        Path logFile = root.resolve("LOG.md");
        if (!Files.exists(logFile)) {
            return false;
        }
        String marker = " | " + stageId + " (stage-gate) | ";
        for (String line : Files.readAllLines(logFile, StandardCharsets.UTF_8)) {
            if (line.startsWith("### ") && line.contains(marker)) {
                return true;
            }
        }
        return false;
    }

    /** Builds the failure message for a step, with the end of the output. */
    private static String failure(String step, TestRunner.TestResult result) {
        String output = result.output() == null ? "" : result.output();
        String tail = output.length() > TAIL_LENGTH ? output.substring(output.length() - TAIL_LENGTH) : output;
        return step + " failed" + (result.timedOut() ? " (timed out)" : "")
                + " with exit code " + result.exitCode() + "; end of output: " + tail;
    }

    /** Writes the notice file for the Stage and returns a FAILED result. */
    private Result fail(String stageId, String message) throws IOException {
        Path notice = noticeFile(stageId);
        Files.createDirectories(notice.getParent());
        List<String> lines = List.of(
                "stage-gate v" + VERSION + " FAILED for " + stageId,
                "Time: " + clock.instant(),
                "Failure: " + SecretRedactor.redact(message),
                "What to do: see harness/skills/stage-gate/SKILL.md, section Recovery");
        Files.write(notice, lines, StandardCharsets.UTF_8);
        return new Result(Outcome.FAILED, message);
    }

    /** Returns the path of the notice file for the Stage. */
    private Path noticeFile(String stageId) {
        return root.resolve("state").resolve("notices").resolve("stage-gate-" + stageId + ".txt");
    }
}
