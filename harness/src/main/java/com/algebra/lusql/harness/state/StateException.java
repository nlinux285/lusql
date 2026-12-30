package com.algebra.lusql.harness.state;

import com.algebra.lusql.harness.HarnessException;

/** run.json is invalid: bad JSON, a missing or unknown field, a wrong value, or a wrong format version. */
public class StateException extends HarnessException {

    public StateException(String message) {
        super(message);
    }
}
