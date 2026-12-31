package com.algebra.lusql.harness.policy;

import java.util.Locale;

/**
 * Stateless policy engine. Decides only from the kind and target of a proposed action.
 */
public final class PolicyEngine {

    private static final String[] SECRET_MARKERS = {".env", "id_rsa", ".pem", "credentials"};
    private static final String[] SECRET_PARTS = {"secret", "secrets", ".secret", ".secrets"};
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

    /**
     * A target names a secret when it contains one of the fixed markers, when any path part is exactly
     * 'secret', 'secrets', '.secret' or '.secrets', or when the file name starts with 'secret.' or
     * 'secrets.' or ends with '.secret' or '.secrets'. Ordinary code files such as SecretRedactor.java
     * are not secrets.
     */
    private static boolean namesSecret(String target) {
        String lower = target.toLowerCase(Locale.ROOT);
        for (String marker : SECRET_MARKERS) {
            if (lower.contains(marker)) {
                return true;
            }
        }
        String[] parts = lower.split("/");
        for (String part : parts) {
            for (String secretPart : SECRET_PARTS) {
                if (part.equals(secretPart)) {
                    return true;
                }
            }
        }
        String name = parts.length == 0 ? "" : parts[parts.length - 1];
        return name.startsWith("secret.")
                || name.startsWith("secrets.")
                || name.endsWith(".secret")
                || name.endsWith(".secrets");
    }

    private static boolean leavesProject(String target) {
        return target.startsWith("/")
                || target.contains("..")
                || target.indexOf('\\') >= 0
                || target.indexOf(':') >= 0
                || target.length() > MAX_TARGET_LENGTH;
    }
}
