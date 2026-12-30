package com.algebra.lusql.harness.agents;

/**
 * A model call that gave no answer. {@link #retriable()} tells the loop whether asking again may
 * help (a timeout, a busy server) or is hopeless (the program is missing, the login is wrong).
 */
public final class ModelFailureException extends Exception {

    private final boolean retriable;

    private ModelFailureException(boolean retriable, String message, Throwable cause) {
        super(message, cause);
        this.retriable = retriable;
    }

    public static ModelFailureException retriable(String message) {
        return new ModelFailureException(true, message, null);
    }

    public static ModelFailureException fatal(String message) {
        return new ModelFailureException(false, message, null);
    }

    public static ModelFailureException fatal(String message, Throwable cause) {
        return new ModelFailureException(false, message, cause);
    }

    public boolean retriable() {
        return retriable;
    }
}
