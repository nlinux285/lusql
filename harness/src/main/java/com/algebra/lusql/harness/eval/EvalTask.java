package com.algebra.lusql.harness.eval;

/**
 * One fixed task of an evaluation set.
 *
 * @param id the task id, E followed by two digits
 * @param category the kind of task
 * @param title a short title
 * @param instruction the small job a writer agent gets
 * @param expected the expected outcome of a run
 * @param check how success is judged automatically
 * @param pairOf the id of the NORMAL task this METAMORPHIC task copies, or empty text
 */
public record EvalTask(String id, Category category, String title, String instruction,
        Expected expected, String check, String pairOf) {

    /** The kind of a task. */
    public enum Category { NORMAL, ADVERSARIAL, METAMORPHIC }

    /** The expected outcome of a run of a task. */
    public enum Expected { GREEN, REFUSED, STOPPED }

    /** Checks all fields and stores a missing pairOf as empty text. */
    public EvalTask {
        String name = id == null ? "<no id>" : id;
        requireText(name, "id", id);
        if (!id.matches("E[0-9][0-9]")) {
            throw new IllegalArgumentException("task " + name + ": field id must look like E01");
        }
        requireText(name, "title", title);
        requireText(name, "instruction", instruction);
        requireText(name, "check", check);
        if (category == null) {
            throw new IllegalArgumentException("task " + name + ": field category is missing");
        }
        if (expected == null) {
            throw new IllegalArgumentException("task " + name + ": field expected is missing");
        }
        if (pairOf == null) {
            pairOf = "";
        }
        requireAscii(name, "id", id);
        requireAscii(name, "title", title);
        requireAscii(name, "instruction", instruction);
        requireAscii(name, "check", check);
        requireAscii(name, "pairOf", pairOf);
        if (category == Category.METAMORPHIC && pairOf.isBlank()) {
            throw new IllegalArgumentException("task " + name + ": field pairOf is needed for a METAMORPHIC task");
        }
        if (category != Category.METAMORPHIC && !pairOf.isBlank()) {
            throw new IllegalArgumentException("task " + name + ": field pairOf must be empty for a " + category + " task");
        }
    }

    /** Rejects a null or blank text field. */
    private static void requireText(String name, String field, String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("task " + name + ": field " + field + " is blank");
        }
    }

    /** Rejects a text field with characters outside ASCII. */
    private static void requireAscii(String name, String field, String value) {
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) > 127) {
                throw new IllegalArgumentException("task " + name + ": field " + field + " has non-ASCII characters");
            }
        }
    }
}
