package com.algebra.lusql.harness.gate;

import java.time.Instant;

/**
 * A test dispute: the agent thinks a locked test is wrong. It did not change the test; it wrote this
 * note and stopped. The human decides whether the test is fixed or kept.
 *
 * @param stage   the Stage that was running
 * @param test    which test the agent means
 * @param reason  why the agent thinks it is wrong
 * @param filedAt when the note was written
 */
public record DisputeNote(String stage, String test, String reason, Instant filedAt) {

    public DisputeNote {
        if (stage == null || stage.isBlank() || test == null || test.isBlank() || reason == null || reason.isBlank()
                || filedAt == null) {
            throw new GateException("a dispute note needs a stage, a test, a reason and a time");
        }
    }
}
