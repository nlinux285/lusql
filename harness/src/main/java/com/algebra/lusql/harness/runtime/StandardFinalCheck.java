package com.algebra.lusql.harness.runtime;

import java.io.IOException;
import java.time.Duration;
import java.util.Optional;
import java.util.Set;

/**
 * The standard final-state check: every file the model wrote still exists, and the Stage's test
 * command passes. (The full green gate, with all earlier tests, is added in P1.S3.)
 */
public final class StandardFinalCheck implements FinalStateCheck {

    private final ProjectFiles files;
    private final TestRunner tests;
    private final String testCommand;
    private final Duration testTimeout;

    public StandardFinalCheck(ProjectFiles files, TestRunner tests, String testCommand, Duration testTimeout) {
        this.files = files;
        this.tests = tests;
        this.testCommand = testCommand;
        this.testTimeout = testTimeout;
    }

    @Override
    public Optional<String> problem(Set<String> filesWritten) {
        try {
            for (String path : filesWritten) {
                if (!files.exists(path)) {
                    return Optional.of("the file '" + path + "' that the model wrote does not exist");
                }
            }
            TestRunner.TestResult result = tests.run(testCommand, testTimeout);
            if (result.timedOut()) {
                return Optional.of("the test command timed out");
            }
            if (!result.passed()) {
                return Optional.of("the test command failed with exit code " + result.exitCode());
            }
            return Optional.empty();
        } catch (IOException | ActionException e) {
            return Optional.of("the final check could not run: " + e.getMessage());
        }
    }
}
