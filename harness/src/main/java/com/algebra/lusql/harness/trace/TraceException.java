package com.algebra.lusql.harness.trace;

import com.algebra.lusql.harness.HarnessException;

/** A trace file is unreadable or breaks the rules of a trace (for example a child that points at no parent). */
public class TraceException extends HarnessException {

    public TraceException(String message) {
        super(message);
    }
}
