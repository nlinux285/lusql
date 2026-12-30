package com.algebra.lusql.harness.log;

import com.algebra.lusql.harness.HarnessException;

/** An older part of LOG.md was changed or removed, or its checkpoint is unreadable. Nothing was written. */
public class LogTamperedException extends HarnessException {

    public LogTamperedException(String message) {
        super(message);
    }
}
