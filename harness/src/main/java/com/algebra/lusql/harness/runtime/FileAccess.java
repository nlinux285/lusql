package com.algebra.lusql.harness.runtime;

import java.io.IOException;

/**
 * The loop's hands for files. A forbidden request throws {@link ActionException}; a normal problem
 * (such as a missing file) is reported as text or as an {@link IOException}.
 */
public interface FileAccess {

    /** Reads a file. A missing file gives an "error: ..." text, not an exception. */
    String read(String path) throws IOException;

    /** Writes a file that matches the allowed patterns. Returns a short confirmation. */
    String write(String path, String content) throws IOException;

    /** True if the file exists inside the project. */
    boolean exists(String path) throws IOException;
}
