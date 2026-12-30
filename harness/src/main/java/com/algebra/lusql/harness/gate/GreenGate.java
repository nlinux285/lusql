package com.algebra.lusql.harness.gate;

import com.algebra.lusql.harness.contract.StageContract;
import com.algebra.lusql.harness.runtime.FinalStateCheck;
import com.algebra.lusql.harness.runtime.TestRunner;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The green gate: work passes only if (1) everything compiles, (2) this Stage's test passes,
 * (3) every test of the project passes, so earlier Stages are not broken, and (4) the goal check
 * finds the files the Stage was meant to produce. The steps run in this order and the gate stops at
 * the first failure. Before every command the test lock is checked; a broken lock stops the whole
 * run with a {@code StopRunException} and the gate runs nothing.
 */
public final class GreenGate {

    static final int DETAIL_TAIL_CHARS = 3_000;

    private final TestRunner runner;
    private final GateCommands commands;
    private final TestLockGuard guard;
    private final FinalStateCheck goalCheck;
    private final Duration stepTimeout;

    public GreenGate(TestRunner runner, GateCommands commands, TestLockGuard guard, FinalStateCheck goalCheck,
            Duration stepTimeout) {
        this.runner = runner;
        this.commands = commands;
        this.guard = guard;
        this.goalCheck = goalCheck;
        this.stepTimeout = stepTimeout;
    }

    public GateResult run(StageContract contract, Set<String> filesWritten) throws IOException {
        List<String> passed = new ArrayList<>();
        String[] names = {"compile", "stage test", "all tests"};
        String[] commandLines = {commands.compile(), contract.testCommand(), commands.allTests()};
        for (int i = 0; i < names.length; i++) {
            guard.verify();
            TestRunner.TestResult result = runner.run(commandLines[i], stepTimeout);
            if (result.timedOut()) {
                return failed(names[i], "timed out after " + stepTimeout.toSeconds() + " seconds", passed);
            }
            if (!result.passed()) {
                return failed(names[i], "exit code " + result.exitCode() + "\n" + tail(result.output()), passed);
            }
            passed.add(names[i]);
        }
        guard.verify();
        Optional<String> problem = goalCheck.problem(filesWritten);
        if (problem.isPresent()) {
            return failed("goal check", problem.get(), passed);
        }
        passed.add("goal check");
        return new GateResult(true, null, "", passed);
    }

    private static GateResult failed(String step, String detail, List<String> passed) {
        return new GateResult(false, step, detail, passed);
    }

    private static String tail(String output) {
        return output.length() <= DETAIL_TAIL_CHARS ? output
                : "[start cut off]\n" + output.substring(output.length() - DETAIL_TAIL_CHARS);
    }
}
