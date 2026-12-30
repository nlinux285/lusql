package com.algebra.lusql.harness;

/** Base class of every error the harness reports on purpose (bad form, bad plan, tampered log...). */
public class HarnessException extends RuntimeException {

    public HarnessException(String message) {
        super(message);
    }
}
