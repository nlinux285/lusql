package com.algebra.lusql.harness.plan;

import com.algebra.lusql.harness.HarnessException;

/** PLAN.md has no such row, has the row twice, or the row's status cannot be read. */
public class PlanException extends HarnessException {

    public PlanException(String message) {
        super(message);
    }
}
