package com.algebra.lusql.harness.policy;

import java.util.Locale;

/**
 * Stateless policy engine. Decides only from the kind and target of a proposed action.
 */
public final class PolicyEngine {

    private static final String[] SECRET_MARKERS = {".env", "id_rsa", ".pem", "credentials", "secret"};
    private static final int MAX_TARGET_LENGTH = 260;

    public ActionClass classify(ProposedAction a) {
        if (a == null || a.kind() == null || a.kind() == ProposedAction.Kind.UNKNOWN) {
            return ActionClass.ESCALATE;
        }
        ProposedAction.Kind kind = a.kind();
        String target = a.target();
        if (target != null) {
            if (namesSecret(target)) {
                return ActionClass.DENY;
            }
            if (leavesProject(target)) {
                return ActionClass.DENY;
            }
        } else if (needsFile(kind)) {
            return ActionClass.ESCALATE;
        }
        switch (kind) {
            case READ_FILE:
            case WRITE_FILE:
            case RUN_TEST:
                return ActionClass.AUTO;
            case DELETE_FILE:
            case EDIT_TEST:
            case CHANGE_PLAN:
            case CHANGE_INTERFACE:
            case ADD_DEPENDENCY:
            case NETWORK:
            case COMPLETE_STAGE:
            case COMPLETE_PHASE:
                return ActionClass.APPROVE;
            default:
                return ActionClass.ESCALATE;
        }
    }

    private static boolean needsFile(ProposedAction.Kind kind) {
        return kind == ProposedAction.Kind.READ_FILE
                || kind == ProposedAction.Kind.WRITE_FILE
                || kind == ProposedAction.Kind.DELETE_FILE
                || kind == ProposedAction.Kind.EDIT_TEST;
    }

    private static boolean namesSecret(String target) {
        String lower = target.toLowerCase(Locale.ROOT);
        for (String marker : SECRET_MARKERS) {
            if (lower.contains(marker)) {
                return true;
            }
        }
        return false;
    }

    private static boolean leavesProject(String target) {
        return target.startsWith("/")
                || target.contains("..")
                || target.indexOf('\\') >= 0
                || target.indexOf(':') >= 0
                || target.length() > MAX_TARGET_LENGTH;
    }
}
