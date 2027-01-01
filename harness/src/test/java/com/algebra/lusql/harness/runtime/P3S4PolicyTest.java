package com.algebra.lusql.harness.runtime;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.harness.agents.FakeModel;
import com.algebra.lusql.harness.connect.GatewayFiles;
import com.algebra.lusql.harness.contract.ModelTier;
import com.algebra.lusql.harness.contract.StageContract;
import com.algebra.lusql.harness.gate.FixedCommandRunner;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests for Stage P3.S4: every run_test asks the file door (and so the policy) first, only the
 * approved test command may run, and the observation names the exact command that ran.
 */
class P3S4PolicyTest {

    @TempDir
    Path tempDir;

    private static final FinalStateCheck PASSES = written -> Optional.empty();

    private static StageContract contract() {
        return new StageContract("P9.S1", "goal", "harness-agent", ModelTier.MID, List.of("src/a.txt"), "interface",
                List.of(), "the-test-command", "out of scope", 3, 25);
    }

    private static LoopLimits limits() {
        return new LoopLimits(5, Duration.ofMinutes(25), 1_000_000, 2, Duration.ofMinutes(1));
    }

    private static FakeModel model() {
        return new FakeModel().reply("{\"action\":\"run_test\"}").reply("{\"action\":\"done\",\"summary\":\"ok\"}");
    }

    private static LoopResult runLoop(FileAccess files, TestRunner runner) {
        return new AgentLoop(model(), files, runner, PASSES, Clock.systemUTC()).run(contract(), limits());
    }

    /** A test runner that remembers every call and always gives the same result. */
    static final class RecordingRunner implements TestRunner {
        final List<String> commands = new ArrayList<>();
        final List<Duration> timeouts = new ArrayList<>();
        final TestRunner.TestResult result;

        RecordingRunner(TestRunner.TestResult result) {
            this.result = result;
        }

        RecordingRunner() {
            this(new TestRunner.TestResult(0, "all green", false));
        }

        int calls() {
            return commands.size();
        }

        @Override
        public TestRunner.TestResult run(String command, Duration timeout) {
            commands.add(command);
            timeouts.add(timeout);
            return result;
        }
    }

    /** A file door that does nothing useful and keeps the default checkRunTest. */
    static class PlainFiles implements FileAccess {
        public String read(String path) {
            return "";
        }

        public String write(String path, String content) {
            return "";
        }

        public boolean exists(String path) {
            return false;
        }

        public String edit(String path, String oldText, String newText) {
            return "";
        }
    }

    /** A file door that records every checkRunTest call and can refuse. */
    static final class RecordingFiles extends PlainFiles {
        final List<String> checked = new ArrayList<>();
        boolean refuse;

        @Override
        public void checkRunTest(String command) {
            checked.add(command);
            if (refuse) {
                throw new ActionException("refused by test policy");
            }
        }
    }

    @Test
    void defaultCheckRunTestDoesNothing() {
        FileAccess files = new PlainFiles();
        assertDoesNotThrow(() -> files.checkRunTest("the-test-command"));
        assertDoesNotThrow(() -> files.checkRunTest(null));
    }

    @Test
    void normalRunAsksTheDoorOnceAndNamesTheCommand() {
        RecordingFiles files = new RecordingFiles();
        RecordingRunner runner = new RecordingRunner();
        LoopResult result = runLoop(files, runner);
        assertEquals(RunOutcome.COMPLETED, result.outcome());
        assertEquals(List.of("the-test-command"), files.checked);
        assertEquals(List.of("the-test-command"), runner.commands);
        String observation = result.steps().get(0).observation();
        assertTrue(observation.startsWith("test PASSED"), observation);
        assertTrue(observation.endsWith("command run: the-test-command"), observation);
    }

    @Test
    void refusedRunTestEndsFatalWithoutRunning() {
        RecordingFiles files = new RecordingFiles();
        files.refuse = true;
        RecordingRunner runner = new RecordingRunner();
        LoopResult result = runLoop(files, runner);
        assertEquals(RunOutcome.FATAL_FAILURE, result.outcome());
        assertEquals(0, runner.calls());
        String observation = result.steps().get(0).observation();
        assertTrue(observation.startsWith("forbidden:"), observation);
        assertTrue(observation.contains("refused by test policy"), observation);
    }

    @Test
    void failingRunStillNamesTheCommand() {
        RecordingRunner runner = new RecordingRunner(new TestRunner.TestResult(1, "one test failed", false));
        LoopResult result = runLoop(new RecordingFiles(), runner);
        String observation = result.steps().get(0).observation();
        assertTrue(observation.startsWith("test FAILED (exit code 1)"), observation);
        assertTrue(observation.endsWith("command run: the-test-command"), observation);
    }

    @Test
    void fixedRunnerPassesTheApprovedCommand() throws Exception {
        RecordingRunner delegate = new RecordingRunner();
        FixedCommandRunner fixed = new FixedCommandRunner(delegate, "the-test-command");
        Duration timeout = Duration.ofSeconds(42);
        TestRunner.TestResult result = fixed.run("the-test-command", timeout);
        assertSame(delegate.result, result);
        assertEquals(List.of("the-test-command"), delegate.commands);
        assertEquals(List.of(timeout), delegate.timeouts);
    }

    @Test
    void fixedRunnerRefusesOtherCommands() {
        RecordingRunner delegate = new RecordingRunner();
        FixedCommandRunner fixed = new FixedCommandRunner(delegate, "the-test-command");
        StopRunException e = assertThrows(StopRunException.class,
                () -> fixed.run("rm -rf everything", Duration.ofSeconds(1)));
        assertEquals(RunOutcome.FATAL_FAILURE, e.outcome());
        assertTrue(e.getMessage().contains("not the approved command"), e.getMessage());
        assertThrows(StopRunException.class, () -> fixed.run(null, Duration.ofSeconds(1)));
        assertThrows(StopRunException.class, () -> fixed.run("The-Test-Command", Duration.ofSeconds(1)));
        assertThrows(StopRunException.class, () -> fixed.run("the-test-command ", Duration.ofSeconds(1)));
        assertEquals(0, delegate.calls());
    }

    @Test
    void fixedRunnerConstructorChecksItsArguments() {
        RecordingRunner delegate = new RecordingRunner();
        assertThrows(IllegalArgumentException.class, () -> new FixedCommandRunner(null, "the-test-command"));
        assertThrows(IllegalArgumentException.class, () -> new FixedCommandRunner(delegate, null));
        assertThrows(IllegalArgumentException.class, () -> new FixedCommandRunner(delegate, "   "));
        assertThrows(IllegalArgumentException.class, () -> new FixedCommandRunner(delegate, ""));
    }

    @Test
    void loopWithFixedRunnerForAnotherCommandStops() {
        RecordingRunner runner = new RecordingRunner();
        LoopResult result = runLoop(new RecordingFiles(), new FixedCommandRunner(runner, "another-command"));
        assertEquals(RunOutcome.FATAL_FAILURE, result.outcome());
        assertEquals(0, runner.calls());
    }

    @Test
    void loopWithFixedRunnerForTheContractCommandCompletes() {
        RecordingRunner runner = new RecordingRunner();
        LoopResult result = runLoop(new RecordingFiles(), new FixedCommandRunner(runner, "the-test-command"));
        assertEquals(RunOutcome.COMPLETED, result.outcome());
        assertEquals(1, runner.calls());
    }

    @Test
    void gatewayFilesAllowsRunTestThroughThePolicy() throws Exception {
        GatewayFiles files = GatewayFiles.forPatterns(tempDir, "harness-agent", List.of("src/**"));
        assertDoesNotThrow(() -> files.checkRunTest("the-test-command"));
        FileAccess door = files;
        assertDoesNotThrow(() -> door.checkRunTest("the-test-command"));
    }
}
