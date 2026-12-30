package com.algebra.lusql.harness.gate;

import com.algebra.lusql.harness.HarnessException;

/** A saved gate file (such as the dispute note) is unreadable or has a wrong value. */
public class GateException extends HarnessException {

    public GateException(String message) {
        super(message);
    }
}
