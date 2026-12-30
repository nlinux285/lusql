package com.algebra.lusql.harness.gate;

import static com.algebra.lusql.harness.gate.GateSupport.ALL;
import static com.algebra.lusql.harness.gate.GateSupport.COMPILE;
import static com.algebra.lusql.harness.gate.GateSupport.STAGE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.harness.gate.GateSupport.Shell;
import com.algebra.lusql.harness.runtime.FinalStateCheck;
import com.algebra.lusql.harness.runtime.StopRunException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** P1.S3.T1: the green gate = compile + this Stage's test + all tests + goal check, in this order, stopping at the first failure. */
class GateGreenGateTest {

    @TempDir
    Path root;

    Shell shell = new Shell();
    TestLock lock = TestLock.standard();
    TestLockGuard guard;
    FinalStateCheck goal = written -> Optional.empty();

    @BeforeEach
    void setUp() throws IOException {
        Files.createDirectories(root.resolve("src/test"));
        Files.writeString(root.resolve("src/test/ATest.java"), "@Test void a() {}");
        guard = new TestLockGuard(lock, root, lock.fingerprints(root), m -> { });
    }

    private GateResult run() throws IOException {
        return new GreenGate(shell, new GateCommands(COMPILE, ALL), guard, goal, Duration.ofSeconds(30))
                .run(GateSupport.contract(), Set.of("src/main/A.java"));
    }

    @Test
    void whenEverythingPassesTheGateIsGreenAndRunsTheStepsInOrder() throws IOException {
        GateResult result = run();
        assertTrue(result.green());
        assertNull(result.failedStep());
        assertEquals(List.of(COMPILE, STAGE, ALL), shell.commands);
        assertEquals(List.of("compile", "stage test", "all tests", "goal check"), result.passedSteps());
        assertTrue(result.summary().startsWith("green"));
    }

    @Test
    void aCompileFailureStopsTheGateAtOnce() throws IOException {
        shell.failAlways(COMPILE, "error: cannot find symbol");
        GateResult result = run();
        assertFalse(result.green());
        assertEquals("compile", result.failedStep());
        assertTrue(result.detail().contains("cannot find symbol"));
        assertEquals(List.of(COMPILE), shell.commands);
        assertEquals(List.of(), result.passedSteps());
    }

    @Test
    void aFailingStageTestIsReportedAndLaterStepsAreNotRun() throws IOException {
        shell.failAlways(STAGE, "expected 5 but was 4");
        GateResult result = run();
        assertEquals("stage test", result.failedStep());
        assertTrue(result.detail().contains("expected 5 but was 4"));
        assertEquals(List.of(COMPILE, STAGE), shell.commands);
        assertEquals(List.of("compile"), result.passedSteps());
    }

    @Test
    void anEarlierTestThatBrokeIsCaughtByTheAllTestsStep() throws IOException {
        shell.failAlways(ALL, "OldFeatureTest FAILED");
        GateResult result = run();
        assertEquals("all tests", result.failedStep());
        assertTrue(result.detail().contains("OldFeatureTest FAILED"));
        assertEquals(List.of("compile", "stage test"), result.passedSteps());
    }

    @Test
    void aStepThatTimesOutFailsTheGate() throws IOException {
        shell.timeOut(STAGE);
        GateResult result = run();
        assertEquals("stage test", result.failedStep());
        assertTrue(result.detail().contains("timed out after 30 seconds"));
    }

    @Test
    void theGoalCheckRunsLastAndCanFailTheGate() throws IOException {
        goal = written -> Optional.of("the file 'src/main/A.java' that the model wrote does not exist");
        GateResult result = run();
        assertEquals("goal check", result.failedStep());
        assertTrue(result.detail().contains("does not exist"));
        assertEquals(List.of("compile", "stage test", "all tests"), result.passedSteps());
    }

    @Test
    void theGoalCheckReceivesTheFilesTheModelWrote() throws IOException {
        Set<String>[] seen = new Set[1];
        goal = written -> {
            seen[0] = written;
            return Optional.empty();
        };
        run();
        assertEquals(Set.of("src/main/A.java"), seen[0]);
    }

    @Test
    void aBrokenTestLockStopsTheRunBeforeAnyCommandRuns() throws IOException {
        Files.writeString(root.resolve("src/test/ATest.java"), "@Disabled @Test void a() {}");
        assertThrows(StopRunException.class, this::run);
        assertTrue(shell.commands.isEmpty(), "no command may run when the lock is broken");
    }

    @Test
    void theLockIsCheckedAgainBeforeEveryStep() throws IOException {
        // The stage test "edits" a locked test while it runs; the next step must not run.
        com.algebra.lusql.harness.runtime.TestRunner meddling = (command, timeout) -> {
            if (command.equals(STAGE)) {
                Files.writeString(root.resolve("src/test/ATest.java"), "cheated");
            }
            return new com.algebra.lusql.harness.runtime.TestRunner.TestResult(0, "ok", false);
        };
        GreenGate gate = new GreenGate(meddling, new GateCommands(COMPILE, ALL), guard, goal, Duration.ofSeconds(5));
        assertThrows(StopRunException.class, () -> gate.run(GateSupport.contract(), Set.of()));
    }

    @Test
    void longFailingOutputKeepsOnlyTheEnd() throws IOException {
        shell.failAlways(STAGE, "noise\n".repeat(2_000) + "THE REAL ERROR");
        GateResult result = run();
        assertTrue(result.detail().contains("THE REAL ERROR"));
        assertTrue(result.detail().contains("[start cut off]"));
        assertTrue(result.detail().length() < GreenGate.DETAIL_TAIL_CHARS + 200);
    }

    @Test
    void theRedSummaryNamesTheFailedStep() throws IOException {
        shell.failAlways(ALL, "boom");
        assertTrue(run().summary().startsWith("red at 'all tests'"));
    }

    @Test
    void gateCommandsMustNotBeEmpty() {
        assertThrows(IllegalArgumentException.class, () -> new GateCommands("", ALL));
        assertThrows(IllegalArgumentException.class, () -> new GateCommands(COMPILE, " "));
        assertThrows(IllegalArgumentException.class, () -> new GateCommands(null, ALL));
        GateCommands gradle = GateCommands.gradle();
        assertTrue(gradle.compile().contains("compileJava"));
        assertTrue(gradle.allTests().contains("test"));
    }
}
