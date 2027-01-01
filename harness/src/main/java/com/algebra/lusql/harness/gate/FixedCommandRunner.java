package com.algebra.lusql.harness.gate;

import com.algebra.lusql.harness.runtime.RunOutcome;
import com.algebra.lusql.harness.runtime.StopRunException;
import com.algebra.lusql.harness.runtime.TestRunner;

import java.io.IOException;
import java.time.Duration;

/**
 * A test runner wrapper that lets only the command of the approved Stage form run.
 * Any other command is refused with a stop of the run and is never passed to the wrapped runner.
 */
public final class FixedCommandRunner implements TestRunner {

    private final TestRunner delegate;
    private final String approvedCommand;

    /**
     * Creates the wrapper.
     *
     * @param delegate the runner that really runs the approved command
     * @param approvedCommand the one command that is allowed to run
     */
    public FixedCommandRunner(TestRunner delegate, String approvedCommand) {
        if (delegate == null) {
            throw new IllegalArgumentException("the delegate runner is missing");
        }
        if (approvedCommand == null || approvedCommand.isBlank()) {
            throw new IllegalArgumentException("the approved command is missing or blank");
        }
        this.delegate = delegate;
        this.approvedCommand = approvedCommand;
    }

    /**
     * Runs the command only when it is exactly the approved command; otherwise stops the run.
     */
    @Override
    public TestResult run(String command, Duration timeout) throws IOException {
        if (!approvedCommand.equals(command)) {
            throw new StopRunException(RunOutcome.FATAL_FAILURE,
                    "refused: the test command '" + command + "' is not the approved command of this Stage");
        }
        return delegate.run(command, timeout);
    }
}
