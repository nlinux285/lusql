package com.algebra.lusql.harness.gate;

/** How a gated Stage run ended. Only GREEN means the Stage may be offered to the human for approval. */
public enum StageOutcome {
    /** The gate is green. The Stage waits for the human's approval. */
    GREEN,
    /** Three different fix attempts did not make the gate green. */
    STOPPED_ATTEMPTS_USED,
    /** The Stage's time limit ran out first. */
    STOPPED_TIME,
    /** A locked test was edited or deleted. Not counted as an attempt. */
    STOPPED_TEST_LOCK,
    /** The agent filed a test dispute. Not counted as an attempt. */
    STOPPED_DISPUTE,
    /** The write phase did not finish. */
    STOPPED_WRITE_PHASE,
    /** The model failed in a way that trying again cannot fix. Not counted as an attempt. */
    STOPPED_MODEL_FAILURE,
    /** The gate was green but the independent reviewer said no. A reviewer's no blocks done. */
    STOPPED_REVIEW_REJECTED,
    /** The agent said it is blocked and gave a reason. Not counted as an attempt. */
    STOPPED_BLOCKED;

    public boolean isGreen() {
        return this == GREEN;
    }
}
