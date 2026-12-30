package com.algebra.lusql.harness.state;

import java.util.Locale;

/** Where a run is. Written to run.json in lower case, for example {@code waiting_for_approval}. */
public enum RunStatus {
    IDLE, RUNNING, WAITING_FOR_APPROVAL, STOPPED, DONE;

    public String label() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static RunStatus parse(String text) {
        for (RunStatus status : values()) {
            if (status.label().equals(text)) {
                return status;
            }
        }
        throw new StateException("run.json: unknown status '" + text + "'");
    }
}
