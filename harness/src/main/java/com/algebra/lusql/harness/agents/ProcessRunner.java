package com.algebra.lusql.harness.agents;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

/** Starts one program, optionally feeds it text, and waits for it with a time limit. */
public interface ProcessRunner {

    /**
     * @param command the program and its arguments
     * @param workDir the folder to run in
     * @param stdin   text sent to the program's standard input, or null for none
     * @param timeout how long to wait before the program is killed
     * @throws IOException if the program could not be started
     */
    ProcessResult run(List<String> command, Path workDir, String stdin, Duration timeout) throws IOException;

    /**
     * What a finished (or killed) program left behind.
     *
     * @param exitCode the exit code, or -1 if it was killed after the time limit
     * @param timedOut true if the time limit was reached
     */
    record ProcessResult(int exitCode, String stdout, String stderr, boolean timedOut) {
    }
}
