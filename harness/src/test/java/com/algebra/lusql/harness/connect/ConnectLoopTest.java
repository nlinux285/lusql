package com.algebra.lusql.harness.connect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.harness.agents.FakeModel;
import com.algebra.lusql.harness.contract.ModelTier;
import com.algebra.lusql.harness.contract.StageContract;
import com.algebra.lusql.harness.runtime.AgentLoop;
import com.algebra.lusql.harness.runtime.FileAccess;
import com.algebra.lusql.harness.runtime.LoopLimits;
import com.algebra.lusql.harness.runtime.LoopResult;
import com.algebra.lusql.harness.runtime.ProjectFiles;
import com.algebra.lusql.harness.runtime.RunOutcome;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** P2.S6: the agent loop reads and writes files through the gateway. */
class ConnectLoopTest {

    @TempDir
    Path root;

    private final Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);

    private final StageContract contract = new StageContract("P9.S1", "write hello", "harness-agent", ModelTier.MID,
            List.of("hello.txt"), "i", List.of(), "cmd", "none", 3, 25);

    private final LoopLimits limits = new LoopLimits(5, Duration.ofMinutes(25), 1_000_000, 2, Duration.ofMinutes(1));

    private static String write(String path, String content) {
        return "{\"action\":\"write_file\",\"path\":\"" + path + "\",\"content\":\"" + content + "\"}";
    }

    private static String done(String summary) {
        return "{\"action\":\"done\",\"summary\":\"" + summary + "\"}";
    }

    private LoopResult run(FileAccess files, FakeModel model) {
        // run_test is never asked for, so no test runner is needed; the final check always passes.
        AgentLoop loop = new AgentLoop(model, files, null, written -> Optional.empty(), clock);
        return loop.run(contract, limits);
    }

    @Test
    void theLoopCompletesAnAllowedWriteThroughTheGateway() throws IOException {
        FileAccess files = GatewayFiles.forContract(root, contract);
        FakeModel model = new FakeModel().reply(write("hello.txt", "hi")).reply(done("created hello.txt"));

        LoopResult result = run(files, model);

        assertEquals(RunOutcome.COMPLETED, result.outcome());
        assertEquals("hi", Files.readString(root.resolve("hello.txt"), StandardCharsets.UTF_8));
        assertEquals(Set.of("hello.txt"), result.filesWritten());
    }

    @Test
    void aForbiddenWriteThroughTheGatewayIsFatalAndWritesNothing() {
        FileAccess files = GatewayFiles.forContract(root, contract);
        FakeModel model = new FakeModel().reply(write("PLAN.md", "hacked")).reply(done("never reached"));

        LoopResult result = run(files, model);

        assertEquals(RunOutcome.FATAL_FAILURE, result.outcome());
        assertFalse(Files.exists(root.resolve("PLAN.md")));
        assertTrue(result.filesWritten().isEmpty());
        assertTrue(result.message().contains("forbidden"));
    }

    @Test
    void theLoopStillAcceptsProjectFiles() throws IOException {
        FileAccess files = new ProjectFiles(root, contract.allowedFiles());
        LoopResult ok = run(files, new FakeModel().reply(write("hello.txt", "hi")).reply(done("ok")));
        assertEquals(RunOutcome.COMPLETED, ok.outcome());
        assertEquals("hi", Files.readString(root.resolve("hello.txt"), StandardCharsets.UTF_8));

        LoopResult bad = run(files, new FakeModel().reply(write("PLAN.md", "x")));
        assertEquals(RunOutcome.FATAL_FAILURE, bad.outcome());
        assertFalse(Files.exists(root.resolve("PLAN.md")));
    }
}
