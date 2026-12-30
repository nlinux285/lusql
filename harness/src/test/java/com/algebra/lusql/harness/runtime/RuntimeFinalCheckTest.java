package com.algebra.lusql.harness.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.harness.runtime.RuntimeSupport.ScriptedTests;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** P1.S2.T4: the controller's own final-state check. */
class RuntimeFinalCheckTest {

    @TempDir
    Path root;

    ProjectFiles files;

    @BeforeEach
    void setUp() throws IOException {
        files = new ProjectFiles(root, java.util.List.of("**"));
    }

    private Optional<String> check(ScriptedTests tests, Set<String> written) {
        return new StandardFinalCheck(files, tests, "the test command", Duration.ofSeconds(30)).problem(written);
    }

    @Test
    void everythingInOrderGivesNoProblem() throws IOException {
        files.write("a.txt", "x");
        ScriptedTests tests = ScriptedTests.passing();
        assertEquals(Optional.empty(), check(tests, Set.of("a.txt")));
        assertEquals(java.util.List.of("the test command"), tests.commands);
    }

    @Test
    void aWrittenFileThatIsGoneIsAProblemAndTheTestsAreNotEvenRun() {
        ScriptedTests tests = ScriptedTests.passing();
        Optional<String> problem = check(tests, Set.of("gone.txt"));
        assertTrue(problem.orElseThrow().contains("'gone.txt'"));
        assertTrue(tests.commands.isEmpty());
    }

    @Test
    void failingTestsAreAProblem() {
        assertTrue(check(ScriptedTests.always(2, "red"), Set.of()).orElseThrow().contains("exit code 2"));
    }

    @Test
    void aTimeoutIsAProblem() {
        assertTrue(check(ScriptedTests.timingOut(), Set.of()).orElseThrow().contains("timed out"));
    }

    @Test
    void aTestCommandThatCannotStartIsAProblemNotACrash() {
        assertTrue(check(ScriptedTests.cannotStart(), Set.of()).orElseThrow().contains("could not run"));
    }

    @Test
    void aBadPathInTheWrittenSetIsAProblemNotACrash() {
        assertTrue(check(ScriptedTests.passing(), Set.of("../x")).orElseThrow().contains("could not run"));
    }

    @Test
    void aFolderIsNotAFileThatWasWritten() throws IOException {
        Files.createDirectories(root.resolve("dir"));
        assertTrue(check(ScriptedTests.passing(), Set.of("dir")).orElseThrow().contains("does not exist"));
    }
}
