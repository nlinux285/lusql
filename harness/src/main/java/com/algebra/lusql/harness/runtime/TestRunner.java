package com.algebra.lusql.harness.runtime;

import java.io.IOException;
import java.time.Duration;

/** Runs a Stage's test command. Tests of the loop use a scripted one; real runs use {@link CommandTestRunner}. */
public interface TestRunner {

    /**
     * @throws IOException if the command could not be started at all
     */
    TestResult run(String command, Duration timeout) throws IOException;

    /**
     * @param exitCode the exit code (0 = all tests passed)
     * @param output   what the command printed
     * @param timedOut true if the command was killed for taking too long
     */
    record TestResult(int exitCode, String output, boolean timedOut) {

        public boolean passed() {
            return exitCode == 0 && !timedOut;
        }
    }
}
