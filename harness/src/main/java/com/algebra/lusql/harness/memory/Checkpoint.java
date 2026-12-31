package com.algebra.lusql.harness.memory;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * One durable checkpoint of a Task. Validated on construction; lists and maps are copied immutably.
 */
public record Checkpoint(String stage, String task, String testResult, List<String> filesTouched,
        String planHash, Map<String, String> fileHashes, String source, Instant savedAt, String note) {

    private static final Pattern STAGE = Pattern.compile("P\\d+\\.[A-Z]\\d+");
    private static final Pattern TASK = Pattern.compile("P\\d+\\.[A-Z]\\d+\\.T\\d+");

    public Checkpoint {
        if (stage == null || !STAGE.matcher(stage).matches()) {
            throw new IllegalArgumentException("bad stage: " + stage);
        }
        if (task == null || !TASK.matcher(task).matches() || !task.startsWith(stage + ".")) {
            throw new IllegalArgumentException("bad task: " + task + " (stage " + stage + ")");
        }
        if (!"pass".equals(testResult) && !"fail".equals(testResult) && !"none".equals(testResult)) {
            throw new IllegalArgumentException("bad testResult: " + testResult);
        }
        if (planHash == null || planHash.isBlank()) {
            throw new IllegalArgumentException("planHash is null or blank");
        }
        if (source == null || source.isBlank()) {
            throw new IllegalArgumentException("source is null or blank");
        }
        if (savedAt == null) {
            throw new IllegalArgumentException("savedAt is null");
        }
        if (filesTouched == null) {
            throw new IllegalArgumentException("filesTouched is null");
        }
        if (fileHashes == null) {
            throw new IllegalArgumentException("fileHashes is null");
        }
        for (String f : filesTouched) {
            if (f == null) {
                throw new IllegalArgumentException("filesTouched contains null");
            }
        }
        for (Map.Entry<String, String> e : fileHashes.entrySet()) {
            if (e.getKey() == null || e.getValue() == null) {
                throw new IllegalArgumentException("fileHashes contains null");
            }
        }
        filesTouched = List.copyOf(filesTouched);
        fileHashes = Map.copyOf(fileHashes);
        note = note == null ? "" : note;
    }

    /** Task number of an id like P2.S4.T10 (10), or Integer.MAX_VALUE if not parseable. */
    static int taskNumber(String task) {
        if (task == null) {
            return Integer.MAX_VALUE;
        }
        int i = task.lastIndexOf(".T");
        if (i < 0) {
            return Integer.MAX_VALUE;
        }
        try {
            return Integer.parseInt(task.substring(i + 2));
        } catch (NumberFormatException ex) {
            return Integer.MAX_VALUE;
        }
    }
}
