package com.algebra.lusql.harness.memory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Decides how an interrupted Stage run continues, based on the checkpoints on disk.
 */
public final class ResumePlanner {

    public enum Kind { FRESH, CONTINUE, COMPLETE, STALE, CONFLICT }

    public record Resume(Kind kind, String nextTask, List<String> problems) {
        public Resume {
            Objects.requireNonNull(kind, "kind");
            problems = problems == null ? List.of() : List.copyOf(problems);
        }
    }

    private ResumePlanner() {
    }

    public static Resume resume(CheckpointStore store, String stage, List<String> taskIds,
                                String currentPlanHash, Map<String, String> currentFileHashes) throws IOException {
        Objects.requireNonNull(store, "store");
        Objects.requireNonNull(stage, "stage");
        List<String> tasks = taskIds == null ? List.of() : List.copyOf(taskIds);
        Map<String, String> currentFiles = currentFileHashes == null ? Map.of() : currentFileHashes;

        // (a) unreadable checkpoints
        List<Checkpoint> checkpoints;
        try {
            checkpoints = store.loadStage(stage);
        } catch (CheckpointStore.CheckpointException e) {
            String msg = e.getMessage() == null ? "a checkpoint file could not be read" : e.getMessage();
            return new Resume(Kind.CONFLICT, null, List.of(msg));
        }

        // (b) nothing saved yet
        if (checkpoints.isEmpty()) {
            return new Resume(Kind.FRESH, tasks.isEmpty() ? null : tasks.get(0), List.of());
        }

        Map<String, Checkpoint> byTask = new HashMap<>();
        for (Checkpoint c : checkpoints) {
            byTask.put(c.task(), c);
        }
        Set<String> done = new HashSet<>();
        for (Checkpoint c : checkpoints) {
            if ("pass".equals(c.testResult())) {
                done.add(c.task());
            }
        }

        // (c) conflicts
        List<String> conflicts = new ArrayList<>();
        Set<String> known = new HashSet<>(tasks);
        for (Checkpoint c : checkpoints) {
            if (!known.contains(c.task())) {
                conflicts.add("checkpoint " + c.task() + " names a task that is not in the plan of stage " + stage);
            }
        }
        String firstNotDone = null;
        for (String t : tasks) {
            if (done.contains(t)) {
                if (firstNotDone != null) {
                    conflicts.add("task " + t + " is done but the earlier task " + firstNotDone + " is not done");
                }
            } else if (firstNotDone == null) {
                firstNotDone = t;
            }
        }
        if (!conflicts.isEmpty()) {
            return new Resume(Kind.CONFLICT, null, conflicts);
        }

        // (d) stale
        List<String> stale = new ArrayList<>();
        for (Checkpoint c : checkpoints) {
            if (!Objects.equals(c.planHash(), currentPlanHash)) {
                stale.add("checkpoint " + c.task() + " was made for another plan (plan hash differs)");
            }
            for (Map.Entry<String, String> e : c.fileHashes().entrySet()) {
                String now = currentFiles.get(e.getKey());
                if (now == null) {
                    stale.add("checkpoint " + c.task() + ": file " + e.getKey() + " is missing now");
                } else if (!now.equals(e.getValue())) {
                    stale.add("checkpoint " + c.task() + ": file " + e.getKey() + " has changed since the checkpoint");
                }
            }
        }
        if (!stale.isEmpty()) {
            return new Resume(Kind.STALE, null, stale);
        }

        // (e) continue or complete
        if (firstNotDone != null) {
            return new Resume(Kind.CONTINUE, firstNotDone, List.of());
        }
        return new Resume(Kind.COMPLETE, null, List.of());
    }
}
