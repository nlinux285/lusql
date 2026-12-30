package com.algebra.lusql.harness.runtime;

import com.algebra.lusql.harness.contract.ModelTier;
import com.algebra.lusql.harness.contract.StageContract;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** Shared helpers for the Runtime tests: a toy Stage form, model answers as JSON text, a clock and a scripted test runner. */
final class RuntimeSupport {

    static final String TEST_COMMAND = "gradlew test --tests ToyTest";

    private RuntimeSupport() {
    }

    static StageContract contract(ModelTier tier, List<String> allowedFiles) {
        return new StageContract("P9.S1", "Create a file hello.txt that contains hi.", "toy-agent", tier,
                allowedFiles, "A file hello.txt with the text hi", List.of("P0.S3"), TEST_COMMAND,
                "Everything except hello.txt.", 3, 25);
    }

    static StageContract contract() {
        return contract(ModelTier.MID, List.of("hello.txt", "out/**"));
    }

    static LoopLimits limits(int rounds) {
        return new LoopLimits(rounds, Duration.ofMinutes(25), 1_000_000, 2, Duration.ofMinutes(1));
    }

    static String readAction(String path) {
        JsonObject answer = new JsonObject();
        answer.addProperty("action", "read_file");
        answer.addProperty("path", path);
        return answer.toString();
    }

    static String writeAction(String path, String content) {
        JsonObject answer = new JsonObject();
        answer.addProperty("action", "write_file");
        answer.addProperty("path", path);
        answer.addProperty("content", content);
        return answer.toString();
    }

    static String runTestAction() {
        return "{\"action\":\"run_test\"}";
    }

    static String doneAction(String summary) {
        JsonObject answer = new JsonObject();
        answer.addProperty("action", "done");
        answer.addProperty("summary", summary);
        return answer.toString();
    }

    /** A clock that only moves when a test moves it. */
    static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-12-30T12:00:00Z");

        void advance(Duration amount) {
            now = now.plus(amount);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    /** A test runner that plays back results and remembers what it was asked. */
    static final class ScriptedTests implements TestRunner {
        private final Deque<TestResult> script = new ArrayDeque<>();
        private TestResult fallback;
        private boolean cannotStart;
        final List<String> commands = new ArrayList<>();

        static ScriptedTests passing() {
            return always(0, "BUILD SUCCESSFUL");
        }

        static ScriptedTests always(int exitCode, String output) {
            ScriptedTests runner = new ScriptedTests();
            runner.fallback = new TestResult(exitCode, output, false);
            return runner;
        }

        static ScriptedTests timingOut() {
            ScriptedTests runner = new ScriptedTests();
            runner.fallback = new TestResult(-1, "partial output", true);
            return runner;
        }

        static ScriptedTests cannotStart() {
            ScriptedTests runner = new ScriptedTests();
            runner.cannotStart = true;
            return runner;
        }

        ScriptedTests first(int exitCode, String output) {
            script.add(new TestResult(exitCode, output, false));
            return this;
        }

        @Override
        public TestResult run(String command, Duration timeout) throws IOException {
            commands.add(command);
            if (cannotStart) {
                throw new IOException("cannot start the test command");
            }
            TestResult next = script.poll();
            return next != null ? next : fallback;
        }
    }
}
