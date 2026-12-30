package com.algebra.lusql.harness.gate;

import com.algebra.lusql.harness.runtime.TestRunner;
import java.io.IOException;
import java.time.Duration;

/** A test runner that checks the test lock before every run, and runs nothing if the lock is broken. */
public final class LockedTestRunner implements TestRunner {

    private final TestRunner delegate;
    private final TestLockGuard guard;

    public LockedTestRunner(TestRunner delegate, TestLockGuard guard) {
        this.delegate = delegate;
        this.guard = guard;
    }

    @Override
    public TestResult run(String command, Duration timeout) throws IOException {
        guard.verify();
        return delegate.run(command, timeout);
    }
}
