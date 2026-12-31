package com.algebra.lusql.harness.policy;

/**
 * A proposed action described only by its kind and its target (file path or short name, may be null).
 */
public record ProposedAction(Kind kind, String target) {

    /** The kinds of actions the policy layer knows about. */
    public enum Kind {
        READ_FILE,
        WRITE_FILE,
        RUN_TEST,
        DELETE_FILE,
        EDIT_TEST,
        CHANGE_PLAN,
        CHANGE_INTERFACE,
        ADD_DEPENDENCY,
        NETWORK,
        COMPLETE_STAGE,
        COMPLETE_PHASE,
        UNKNOWN
    }
}
