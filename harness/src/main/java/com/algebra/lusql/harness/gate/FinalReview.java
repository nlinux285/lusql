package com.algebra.lusql.harness.gate;

import com.algebra.lusql.harness.contract.StageContract;
import java.io.IOException;
import java.util.Set;

/**
 * The last step before a green Stage is offered to the human: a second opinion from a reviewer that
 * did not do the work. A "no" blocks "done".
 */
@FunctionalInterface
public interface FinalReview {

    /** No review: used when a run is not meant to have one (and in older tests). Always approves. */
    FinalReview NONE = (contract, filesWritten, gate) -> new ReviewVerdict(true, "no independent review was configured", 0, 0);

    /**
     * @param filesWritten the files the agent wrote during the run
     * @param gate         the green gate result that led here
     */
    ReviewVerdict review(StageContract contract, Set<String> filesWritten, GateResult gate) throws IOException;

    /** The model tier the reviewer uses, for the trace. */
    default String modelLabel() {
        return "none";
    }
}
