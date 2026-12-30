package com.algebra.lusql.harness.agents;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.harness.runtime.CommandTestRunner;
import com.algebra.lusql.harness.runtime.TestRunner;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The real process runner, tested with small Java programs, and the shell wrapper of the test runner. */
class RuntimeProcessRunnerTest {

    @TempDir
    Path dir;

    private final SystemProcessRunner runner = new SystemProcessRunner();

    private static String java() {
        boolean windows = System.getProperty("os.name", "").toLowerCase().contains("win");
        return Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java").toString();
    }

    /** Writes a one-file Java program and returns the command that runs it. */
    private List<String> program(String name, String body, String... args) throws IOException {
        Path file = dir.resolve(name + ".java");
        Files.writeString(file, "public class " + name + " { public static void main(String[] args) throws Exception { "
                + body + " } }", StandardCharsets.UTF_8);
        List<String> command = new ArrayList<>(List.of(java(), file.toString()));
        command.addAll(List.of(args));
        return command;
    }

    @Test
    void exitCodeAndBothOutputStreamsAreCaptured() throws IOException {
        List<String> command = program("Talk",
                "System.out.println(\"to out\"); System.err.println(\"to err\"); System.exit(3);");
        ProcessRunner.ProcessResult result = runner.run(command, dir, null, Duration.ofSeconds(60));
        assertEquals(3, result.exitCode());
        assertFalse(result.timedOut());
        assertTrue(result.stdout().contains("to out"));
        assertTrue(result.stderr().contains("to err"));
        assertFalse(result.stdout().contains("to err"));
    }

    @Test
    void theInputTextReachesTheProgramAsUtf8() throws IOException {
        List<String> command = program("Echo", "System.out.write(System.in.readAllBytes()); System.out.flush();");
        ProcessRunner.ProcessResult result =
                runner.run(command, dir, "caf\u00e9 \u2013 \"quoted\"\nsecond line", Duration.ofSeconds(60));
        assertEquals(0, result.exitCode());
        assertEquals("caf\u00e9 \u2013 \"quoted\"\nsecond line", result.stdout());
    }

    @Test
    void aProgramThatRunsTooLongIsKilledAndReportedAsTimedOut() throws IOException {
        List<String> command = program("Sleepy", "Thread.sleep(120_000);");
        long start = System.nanoTime();
        ProcessRunner.ProcessResult result = runner.run(command, dir, null, Duration.ofSeconds(3));
        long seconds = Duration.ofNanos(System.nanoTime() - start).toSeconds();
        assertTrue(result.timedOut());
        assertEquals(-1, result.exitCode());
        assertTrue(seconds < 40, "the program was not killed in time: " + seconds + " seconds");
    }

    @Test
    void hugeOutputIsCappedAndDoesNotBlockTheProgram() throws IOException {
        List<String> command = program("Big",
                "byte[] chunk = new byte[1000]; java.util.Arrays.fill(chunk, (byte) 'x'); "
                        + "for (int i = 0; i < 3000; i++) System.out.write(chunk); System.out.flush();");
        ProcessRunner.ProcessResult result = runner.run(command, dir, null, Duration.ofSeconds(60));
        assertEquals(0, result.exitCode());
        assertFalse(result.timedOut());
        assertEquals(SystemProcessRunner.MAX_CAPTURE_BYTES, result.stdout().length());
    }

    @Test
    void aProgramThatDoesNotExistThrowsIoException() {
        assertThrows(IOException.class,
                () -> runner.run(List.of("this-program-does-not-exist-12345"), dir, null, Duration.ofSeconds(5)));
    }

    @Test
    void aProgramThatIgnoresItsInputStillFinishes() throws IOException {
        List<String> command = program("Ignore", "System.out.println(\"done\");");
        ProcessRunner.ProcessResult result = runner.run(command, dir, "x".repeat(2_000_000), Duration.ofSeconds(60));
        assertEquals(0, result.exitCode());
        assertTrue(result.stdout().contains("done"));
    }

    // ---- CommandTestRunner ----

    @Test
    void theTestRunnerHandsTheWholeCommandToTheShell() throws IOException {
        List<List<String>> commands = new ArrayList<>();
        List<Path> dirs = new ArrayList<>();
        ProcessRunner stub = (command, workDir, stdin, timeout) -> {
            commands.add(command);
            dirs.add(workDir);
            return new ProcessRunner.ProcessResult(0, "out text", "err text", false);
        };
        TestRunner.TestResult result = new CommandTestRunner(stub, dir).run(".\\gradlew.bat test --tests \"*A*\"",
                Duration.ofSeconds(5));
        assertEquals(1, commands.size());
        assertEquals(".\\gradlew.bat test --tests \"*A*\"", commands.get(0).get(commands.get(0).size() - 1));
        assertEquals(dir, dirs.get(0));
        assertTrue(result.passed());
        assertEquals("out text\nerr text", result.output());
    }

    @Test
    void theTestRunnerReportsFailureAndTimeout() throws IOException {
        TestRunner failing = new CommandTestRunner((c, w, s, t) -> new ProcessRunner.ProcessResult(1, "red", "", false), dir);
        assertFalse(failing.run("x", Duration.ofSeconds(1)).passed());
        TestRunner timedOut = new CommandTestRunner((c, w, s, t) -> new ProcessRunner.ProcessResult(-1, "", "", true), dir);
        TestRunner.TestResult result = timedOut.run("x", Duration.ofSeconds(1));
        assertTrue(result.timedOut());
        assertFalse(result.passed());
    }

    @Test
    void aRealShellCommandPassesOrFailsByItsExitCode() throws IOException {
        TestRunner real = new CommandTestRunner(runner, dir);
        assertTrue(real.run("exit 0", Duration.ofSeconds(60)).passed());
        TestRunner.TestResult failed = real.run("exit 3", Duration.ofSeconds(60));
        assertFalse(failed.passed());
        assertEquals(3, failed.exitCode());
        assertTrue(real.run("echo hello-from-the-shell", Duration.ofSeconds(60)).output().contains("hello-from-the-shell"));
    }
}
