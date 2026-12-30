package com.algebra.lusql.harness.runtime;

/** How a model loop ended. Only COMPLETED counts as success. */
public enum RunOutcome {
    /** The model said "done" and the controller's own check agreed. */
    COMPLETED,
    /** The model said "done" but the controller's own check found a problem. */
    FINAL_CHECK_FAILED,
    STOPPED_MAX_ROUNDS,
    STOPPED_MAX_TIME,
    STOPPED_MAX_TOKENS,
    /** A hopeless failure: unreadable or forbidden answer, or a model error that retrying cannot fix. */
    FATAL_FAILURE,
    /** A temporary failure kept happening until the retry limit was used up. */
    RETRIES_EXHAUSTED;

    public boolean isSuccess() {
        return this == COMPLETED;
    }
}
