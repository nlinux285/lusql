package com.algebra.lusql.harness.runtime;

import java.io.IOException;

/**
 * The loop's hands for project files. Implementations decide which paths may be read and written;
 * a forbidden request throws {@link ActionException}, a normal problem is reported as text or as an
 * {@link IOException}.
 */
public interface FileAccess {

    /** Reads one project file and returns its text (or an error text the model can see). */
    String read(String path) throws IOException;

    /** Replaces (or creates) one file and returns a short confirmation. */
    String write(String path, String content) throws IOException;

    /** True if the file exists and may be read. */
    boolean exists(String path) throws IOException;

    /**
     * Called before every run_test. An implementation that checks a policy throws an ActionException to refuse.
     * The default allows everything.
     */
    default void checkRunTest(String command) throws IOException {
    }

    /**
     * Replaces one exact piece of text in an existing file and returns a short confirmation, or a text
     * starting with "error:" for a normal problem. Not every implementation supports it.
     */
    default String edit(String path, String oldText, String newText) throws IOException {
        throw new ActionException("edit_file is not available here");
    }
}
