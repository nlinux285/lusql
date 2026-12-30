package com.algebra.lusql.harness.plan;

import com.algebra.lusql.harness.io.AtomicFile;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Reads and updates the Task status tables in PLAN.md.
 *
 * <p>A Task row is a table row whose first cell is a Task ID such as {@code P4.S1.T2}; its last
 * cell is the status. Everything else in the file is left alone: when a status changes, only the
 * text of that one cell is replaced, and line endings and all other characters stay byte for byte
 * the same. Table rows inside code fences are ignored. A Stage has no status cell of its own: its
 * status is worked out from its Tasks.
 */
public final class PlanFile {

    private static final Pattern TASK_ID = Pattern.compile("P\\d+\\.[A-Z]\\d+\\.T\\d+");
    private static final Pattern STAGE_ID = Pattern.compile("P\\d+\\.[A-Z]\\d+");

    private final Path file;

    public PlanFile(Path file) {
        this.file = file;
    }

    /** The status of one Task. */
    public Status taskStatus(String taskId) throws IOException {
        requireTaskId(taskId);
        return statusOf(uniqueRow(read(), taskId));
    }

    /**
     * The status of a Stage, worked out from its Tasks: DONE if all are done, BLOCKED if any is
     * blocked, TODO if none has started, otherwise IN_PROGRESS.
     */
    public Status stageStatus(String stageId) throws IOException {
        if (stageId == null || !STAGE_ID.matcher(stageId).matches()) {
            throw new IllegalArgumentException("not a Stage ID: " + stageId);
        }
        List<Status> statuses = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Row row : rows(read())) {
            if (row.id().startsWith(stageId + ".T")) {
                if (!seen.add(row.id())) {
                    throw new PlanException("task " + row.id() + " appears in more than one row");
                }
                statuses.add(statusOf(row));
            }
        }
        if (statuses.isEmpty()) {
            throw new PlanException("no Task rows found for Stage " + stageId);
        }
        if (statuses.stream().allMatch(s -> s == Status.DONE)) {
            return Status.DONE;
        }
        if (statuses.contains(Status.BLOCKED)) {
            return Status.BLOCKED;
        }
        if (statuses.stream().allMatch(s -> s == Status.TODO)) {
            return Status.TODO;
        }
        return Status.IN_PROGRESS;
    }

    /** Changes the status of one Task. Only that row's status cell is rewritten. */
    public void setTaskStatus(String taskId, Status newStatus) throws IOException {
        requireTaskId(taskId);
        String text = read();
        Row row = uniqueRow(text, taskId);
        statusOf(row); // the current status must be readable, or something is wrong with the row
        String updated = text.substring(0, row.statusStart()) + " " + newStatus.label() + " "
                + text.substring(row.statusEnd());
        if (!updated.equals(text)) {
            AtomicFile.write(file, updated.getBytes(StandardCharsets.UTF_8));
        }
    }

    /** All Task IDs in file order. */
    public List<String> taskIds() throws IOException {
        List<String> ids = new ArrayList<>();
        for (Row row : rows(read())) {
            ids.add(row.id());
        }
        return ids;
    }

    /** All Stage IDs that have Task rows, in file order, each once (P1.S2.T3 gives P1.S2). */
    public List<String> stageIds() throws IOException {
        List<String> stages = new ArrayList<>();
        for (Row row : rows(read())) {
            String stage = row.id().substring(0, row.id().lastIndexOf(".T"));
            if (!stages.contains(stage)) {
                stages.add(stage);
            }
        }
        return stages;
    }

    /** Checks the whole plan: every Task row has a readable status and no Task ID appears twice. */
    public void checkAll() throws IOException {
        Set<String> seen = new HashSet<>();
        for (Row row : rows(read())) {
            if (!seen.add(row.id())) {
                throw new PlanException("task " + row.id() + " appears in more than one row");
            }
            statusOf(row);
        }
    }

    private String read() throws IOException {
        return Files.readString(file, StandardCharsets.UTF_8);
    }

    private static void requireTaskId(String taskId) {
        if (taskId == null || !TASK_ID.matcher(taskId).matches()) {
            throw new IllegalArgumentException("not a Task ID: " + taskId);
        }
    }

    private static Status statusOf(Row row) {
        return Status.parseCell(row.statusText()).orElseThrow(() -> new PlanException(
                "line " + row.line() + ": task " + row.id() + " has an unknown status '"
                        + row.statusText().strip() + "'"));
    }

    private static Row uniqueRow(String text, String taskId) {
        List<Row> matches = new ArrayList<>();
        for (Row row : rows(text)) {
            if (row.id().equals(taskId)) {
                matches.add(row);
            }
        }
        if (matches.isEmpty()) {
            throw new PlanException("no row found for task " + taskId);
        }
        if (matches.size() > 1) {
            throw new PlanException("task " + taskId + " appears in more than one row (lines "
                    + matches.get(0).line() + " and " + matches.get(1).line() + ")");
        }
        return matches.get(0);
    }

    /** One Task row: where its status text sits in the file, as character positions. */
    private record Row(String id, String statusText, int line, int statusStart, int statusEnd) {
    }

    private static List<Row> rows(String text) {
        List<Row> rows = new ArrayList<>();
        boolean inFence = false;
        int lineNumber = 0;
        int pos = 0;
        while (pos < text.length()) {
            int lineStart = pos;
            int newline = text.indexOf('\n', pos);
            int lineEnd = newline < 0 ? text.length() : newline;
            pos = newline < 0 ? text.length() : newline + 1;
            int contentEnd = (lineEnd > lineStart && text.charAt(lineEnd - 1) == '\r') ? lineEnd - 1 : lineEnd;
            lineNumber++;

            String content = text.substring(lineStart, contentEnd);
            String stripped = content.strip();
            if (stripped.startsWith("```")) {
                inFence = !inFence;
                continue;
            }
            if (inFence || !stripped.startsWith("|") || !stripped.endsWith("|")) {
                continue;
            }
            int first = content.indexOf('|');
            int second = content.indexOf('|', first + 1);
            if (second < 0) {
                continue;
            }
            String id = content.substring(first + 1, second).strip();
            if (!TASK_ID.matcher(id).matches()) {
                continue;
            }
            int last = content.lastIndexOf('|');
            int previous = content.lastIndexOf('|', last - 1);
            if (previous <= second) {
                throw new PlanException("line " + lineNumber + ": task " + id + " has no status column");
            }
            rows.add(new Row(id, content.substring(previous + 1, last), lineNumber,
                    lineStart + previous + 1, lineStart + last));
        }
        return rows;
    }
}
