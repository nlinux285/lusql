package com.algebra.lusql.harness.gate;

import com.algebra.lusql.harness.runtime.RunOutcome;
import com.algebra.lusql.harness.runtime.StopRunException;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;

/**
 * Holds the current lock and checks it. {@link #verify()} is called before every test run: if a
 * locked file was edited or deleted it throws {@link StopRunException} (the run stops at once, and
 * this is never counted as an attempt). Files that were added since are accepted and locked.
 */
public final class TestLockGuard {

    /** Told whenever the set of locked files grows, so that it can be saved. */
    @FunctionalInterface
    public interface Listener {
        void changed(Map<String, String> locked) throws IOException;
    }

    private final TestLock lock;
    private final Path root;
    private final Map<String, String> locked;
    private final Listener listener;

    public TestLockGuard(TestLock lock, Path root, Map<String, String> locked, Listener listener) {
        this.lock = lock;
        this.root = root;
        this.locked = new TreeMap<>(locked);
        this.listener = listener;
    }

    public void verify() throws IOException {
        TestLock.Report report = lock.check(root, locked);
        if (report.violated()) {
            throw new StopRunException(RunOutcome.TEST_LOCK_VIOLATED,
                    "a locked test was changed (" + report.describe() + "). The run stops and waits for the human.");
        }
        if (!report.added().isEmpty()) {
            Map<String, String> now = lock.fingerprints(root);
            for (String path : report.added()) {
                locked.put(path, now.get(path));
            }
            listener.changed(Map.copyOf(locked));
        }
    }

    /** The files locked right now, with their fingerprints. */
    public Map<String, String> locked() {
        return Map.copyOf(locked);
    }
}
