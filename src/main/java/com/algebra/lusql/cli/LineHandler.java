package com.algebra.lusql.cli;

/**
 * The one place that decides what a single input line means: "given one line of text, say what
 * to do". The interactive shell and the script runner are only two ways of feeding lines to it,
 * so they behave identically. In Phase 7 the echo handler is replaced by one that calls
 * {@code engine.execute(sql)}.
 */
@FunctionalInterface
public interface LineHandler {

    /** Handles one line. The line has no line ending. */
    LineResult handle(String line);
}
