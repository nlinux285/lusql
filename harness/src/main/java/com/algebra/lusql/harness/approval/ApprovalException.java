package com.algebra.lusql.harness.approval;

import com.algebra.lusql.harness.HarnessException;

/** The approvals file is unreadable, or an approval or rejection is not allowed right now. */
public class ApprovalException extends HarnessException {

    public ApprovalException(String message) {
        super(message);
    }
}
