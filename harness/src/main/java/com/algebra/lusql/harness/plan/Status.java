package com.algebra.lusql.harness.plan;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The four statuses a Task can have in PLAN.md. */
public enum Status {
    TODO("todo"),
    IN_PROGRESS("in progress"),
    DONE("done"),
    BLOCKED("blocked");

    // The word, optionally followed by a note in brackets, for example "in progress (waiting for you)".
    private static final Pattern CELL =
            Pattern.compile("^(todo|in progress|done|blocked)(\\s*\\(.*\\))?$", Pattern.CASE_INSENSITIVE);

    private final String label;

    Status(String label) {
        this.label = label;
    }

    /** The word written in PLAN.md. */
    public String label() {
        return label;
    }

    /** Reads the text of a status cell; empty if it is not one of the four statuses. */
    public static Optional<Status> parseCell(String cell) {
        Matcher matcher = CELL.matcher(cell.strip());
        if (!matcher.matches()) {
            return Optional.empty();
        }
        String word = matcher.group(1).toLowerCase(Locale.ROOT);
        for (Status status : values()) {
            if (status.label.equals(word)) {
                return Optional.of(status);
            }
        }
        return Optional.empty();
    }
}
