package com.algebra.lusql.harness.runtime;

import com.algebra.lusql.harness.HarnessException;

/**
 * Thrown by a part of the controller (for example the test lock) to end the model loop at once with
 * a chosen outcome. The loop catches it and returns that outcome; it is never an "attempt".
 */
public class StopRunException extends HarnessException {

    private final RunOutcome outcome;

    public StopRunException(RunOutcome outcome, String message) {
        super(message);
        this.outcome = outcome;
    }

    public RunOutcome outcome() {
        return outcome;
    }
}
