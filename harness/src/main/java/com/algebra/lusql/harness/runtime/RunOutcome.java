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
    RETRIES_EXHAUSTED,
    /** A locked test file was edited, deleted or disabled. The controller stops at once and asks the human. */
    TEST_LOCK_VIOLATED,
    /** The model believes a locked test is wrong and wrote a dispute instead of changing it. */
    TEST_DISPUTE,
    /** The model says it cannot continue honestly and gave a reason. The run stops and the reason is reported to the human. */
    BLOCKED;

    public boolean isSuccess() {
        return this == COMPLETED;
    }
}
