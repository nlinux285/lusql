package com.algebra.lusql.harness.runtime;

import com.algebra.lusql.harness.agents.ProcessRunner;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;

/** Runs a test command through the system shell (PowerShell on Windows, sh elsewhere) in the project folder. */
public final class CommandTestRunner implements TestRunner {

    private final ProcessRunner runner;
    private final Path workDir;

    public CommandTestRunner(ProcessRunner runner, Path workDir) {
        this.runner = runner;
        this.workDir = workDir;
    }

    @Override
    public TestResult run(String command, Duration timeout) throws IOException {
        ProcessRunner.ProcessResult result = runner.run(shell(command), workDir, null, timeout);
        String output = result.stderr().isBlank() ? result.stdout() : result.stdout() + "\n" + result.stderr();
        return new TestResult(result.exitCode(), output, result.timedOut());
    }

    private static List<String> shell(String command) {
        if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) {
            return List.of("powershell", "-NoProfile", "-NonInteractive", "-Command", command);
        }
        return List.of("sh", "-c", command);
    }
}
