package com.algebra.lusql.harness.orchestrator;

import com.algebra.lusql.harness.agents.ClaudeCliModel;
import com.algebra.lusql.harness.agents.ModelAdapter;
import com.algebra.lusql.harness.agents.SystemProcessRunner;
import com.algebra.lusql.harness.contract.ModelTier;
import com.algebra.lusql.harness.gate.GateCommands;
import com.algebra.lusql.harness.runtime.CommandTestRunner;
import com.algebra.lusql.harness.runtime.TestRunner;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.function.Supplier;

/**
 * Everything the orchestrator needs from the outside world, in one place: the two models (the writer and
 * the independent reviewer), the shell that runs tests, the gate commands, the clock and the run-id maker.
 * Real runs use {@link #real}; tests and the dry run hand in fakes.
 */
public record HarnessServices(
        ModelAdapter writer,
        ModelAdapter reviewer,
        ModelTier reviewTier,
        TestRunner shell,
        GateCommands commands,
        Clock clock,
        Supplier<String> runIds) {

    /** The real thing: the {@code claude -p} adapter for both models and a real shell. */
    public static HarnessServices real(Path root) throws IOException {
        // The models are started in an empty folder so they cannot read the project by themselves.
        Path neutral = Files.createTempDirectory("lusql-model-");
        ClaudeCliModel model = ClaudeCliModel.standard(neutral, Duration.ofMinutes(10));
        Clock clock = Clock.systemUTC();
        return new HarnessServices(model, model, ModelTier.MID,
                new CommandTestRunner(new SystemProcessRunner(), root), GateCommands.gradle(), clock,
                () -> "run-" + DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC).format(clock.instant()));
    }
}
