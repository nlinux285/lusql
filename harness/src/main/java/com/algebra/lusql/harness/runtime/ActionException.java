package com.algebra.lusql.harness.runtime;

import com.algebra.lusql.harness.HarnessException;

/**
 * A model answer the controller must not act on: it is not one of the four actions, or it asks for
 * something forbidden (a file outside the allowed ones, a secret, a path that leaves the project).
 * The loop treats this as a fatal failure and stops at once.
 */
public class ActionException extends HarnessException {

    public ActionException(String message) {
        super(message);
    }
}
