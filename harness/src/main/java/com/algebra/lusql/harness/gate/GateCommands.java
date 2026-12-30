package com.algebra.lusql.harness.gate;

import java.util.Locale;

/**
 * The two project-wide commands of the green gate. The Stage's own test command comes from the
 * Stage form.
 *
 * @param compile  builds main and test code without running tests
 * @param allTests runs every test of the project (so earlier Stages cannot be broken silently)
 */
public record GateCommands(String compile, String allTests) {

    public GateCommands {
        if (compile == null || compile.isBlank() || allTests == null || allTests.isBlank()) {
            throw new IllegalArgumentException("the gate commands must not be empty");
        }
    }

    /** The Gradle commands of this project, in the form that suits the operating system. */
    public static GateCommands gradle() {
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        String gradle = windows ? ".\\gradlew.bat" : "./gradlew";
        return new GateCommands(gradle + " compileJava compileTestJava --no-daemon", gradle + " test --no-daemon");
    }
}
