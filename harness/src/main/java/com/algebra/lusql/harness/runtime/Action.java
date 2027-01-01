package com.algebra.lusql.harness.runtime;

/** The five things a model may ask the controller to do. Anything else is a fatal failure. */
public sealed interface Action {

    /** Read one project file. */
    record ReadFile(String path) implements Action {
    }

    /** Replace (or create) one file inside the Stage's allowed files. */
    record WriteFile(String path, String content) implements Action {
    }

    /** Replace one exact piece of text (that occurs exactly once) in an existing file inside the Stage's allowed files. */
    record EditFile(String path, String oldText, String newText) implements Action {
    }

    /** Run the Stage's test command. The model cannot choose the command. */
    record RunTest() implements Action {
    }

    /** The model thinks a locked test is wrong. It must not change it, so it files a dispute and the run stops. */
    record DisputeTest(String test, String reason) implements Action {
    }

    /** The model says it is stuck and cannot finish honestly. It gives a reason, and the run stops. */
    record Blocked(String reason) implements Action {
    }

    /** The model says it is finished. The controller checks for itself. */
    record Done(String summary) implements Action {
    }

    /** One short line for logs and the prompt history (file contents are not repeated). */
    default String describe() {
        return switch (this) {
            case ReadFile a -> "read_file " + a.path();
            case WriteFile a -> "write_file " + a.path() + " (" + a.content().length() + " characters)";
            case EditFile a -> "edit_file " + a.path() + " (old " + a.oldText().length() + " characters, new "
                    + a.newText().length() + " characters)";
            case RunTest a -> "run_test";
            case DisputeTest a -> "dispute_test " + a.test() + ": " + a.reason();
            case Done a -> "done: " + a.summary();
            case Blocked a -> "blocked: " + a.reason();
        };
    }
}
