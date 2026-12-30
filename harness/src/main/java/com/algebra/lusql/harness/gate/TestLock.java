package com.algebra.lusql.harness.gate;

import com.algebra.lusql.harness.io.Sha256;
import com.algebra.lusql.harness.runtime.GlobMatcher;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The test lock: a fingerprint (SHA-256 of the bytes) of every test file and test-setup file, taken
 * after the write phase. Later the files are compared with the saved fingerprints. Any edited or
 * deleted locked file is a violation, which covers a deleted {@code @Test}, an added
 * {@code @Disabled} and a build script that skips tests, because all of these change the bytes. A
 * file that was newly added is allowed (extra tests only make the check stricter) and gets locked
 * from then on.
 */
public final class TestLock {

    /** Test sources and the build scripts that decide which tests run. */
    public static final List<String> DEFAULT_PATTERNS = List.of(
            "src/test/**",
            "harness/src/test/**",
            "**/build.gradle",
            "settings.gradle",
            "**/junit-platform.properties");

    private final List<String> patterns;

    public TestLock(List<String> patterns) {
        this.patterns = List.copyOf(patterns);
    }

    public static TestLock standard() {
        return new TestLock(DEFAULT_PATTERNS);
    }

    /** The fingerprint of every locked file, by relative path, sorted. */
    public Map<String, String> fingerprints(Path root) throws IOException {
        Map<String, String> result = new TreeMap<>();
        for (String relative : ProjectScan.files(root)) {
            if (isLockedPath(relative)) {
                result.put(relative, Sha256.hex(Files.readAllBytes(root.resolve(relative))));
            }
        }
        return result;
    }

    /** Compares the files on disk with the saved fingerprints. */
    public Report check(Path root, Map<String, String> locked) throws IOException {
        Map<String, String> now = fingerprints(root);
        List<String> modified = new ArrayList<>();
        List<String> deleted = new ArrayList<>();
        List<String> added = new ArrayList<>();
        for (Map.Entry<String, String> entry : locked.entrySet()) {
            String current = now.get(entry.getKey());
            if (current == null) {
                deleted.add(entry.getKey());
            } else if (!current.equals(entry.getValue())) {
                modified.add(entry.getKey());
            }
        }
        for (String path : now.keySet()) {
            if (!locked.containsKey(path)) {
                added.add(path);
            }
        }
        return new Report(modified, deleted, added);
    }

    private boolean isLockedPath(String relative) {
        return patterns.stream().anyMatch(glob -> GlobMatcher.matches(glob, relative));
    }

    /** What changed since the lock was taken. */
    public record Report(List<String> modified, List<String> deleted, List<String> added) {

        public Report {
            modified = List.copyOf(modified);
            deleted = List.copyOf(deleted);
            added = List.copyOf(added);
        }

        /** True if a locked file was edited or deleted. Added files are not a violation. */
        public boolean violated() {
            return !modified.isEmpty() || !deleted.isEmpty();
        }

        public String describe() {
            StringBuilder text = new StringBuilder();
            if (!modified.isEmpty()) {
                text.append("edited: ").append(String.join(", ", modified));
            }
            if (!deleted.isEmpty()) {
                if (text.length() > 0) {
                    text.append("; ");
                }
                text.append("deleted: ").append(String.join(", ", deleted));
            }
            return text.toString();
        }
    }
}
