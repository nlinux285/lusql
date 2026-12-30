package com.algebra.lusql.harness.log;

import java.util.List;

/**
 * One entry of LOG.md, in the format of CLAUDE.md section 11 plus the agent/model field.
 * The time is added by the {@link LogWriter}.
 *
 * @param id           the Task or Stage ID, or a short label such as SETUP (one line, no "|")
 * @param agent        who did it and with which model (one line, no "|")
 * @param action       what was done
 * @param filesChanged the files changed (may be empty)
 * @param testRun      the test command and its result
 * @param attempts     how many attempts were used
 * @param decisions    decisions or deviations, or "none"
 */
public record LogEntry(
        String id,
        String agent,
        String action,
        List<String> filesChanged,
        String testRun,
        int attempts,
        String decisions) {

    public LogEntry {
        id = oneLine(id, "id");
        agent = oneLine(agent, "agent");
        action = text(action, "action");
        testRun = text(testRun, "testRun");
        decisions = text(decisions, "decisions");
        if (filesChanged == null) {
            throw new IllegalArgumentException("filesChanged must not be null");
        }
        filesChanged = List.copyOf(filesChanged);
        if (attempts < 0) {
            throw new IllegalArgumentException("attempts must not be negative");
        }
    }

    private static String oneLine(String value, String field) {
        String text = text(value, field);
        if (text.contains("\n") || text.contains("\r") || text.contains("|")) {
            throw new IllegalArgumentException(field + " must be one line and must not contain '|'");
        }
        return text;
    }

    private static String text(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be empty");
        }
        return value.strip();
    }
}
