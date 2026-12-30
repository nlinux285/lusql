package com.algebra.lusql.harness.approval;

import com.algebra.lusql.harness.HarnessException;

/** A Stage may not start yet. The message says why in plain words. */
public class StartRefusedException extends HarnessException {

    public StartRefusedException(String message) {
        super(message);
    }
}
