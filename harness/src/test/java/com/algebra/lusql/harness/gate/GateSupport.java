package com.algebra.lusql.harness.gate;

import com.algebra.lusql.harness.contract.ModelTier;
import com.algebra.lusql.harness.contract.StageContract;
import com.algebra.lusql.harness.runtime.TestRunner;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Shared helpers for the Gate tests: a toy Stage form, model answers as JSON text, a clock and a scripted shell. */
public final class GateSupport {

    public static final String COMPILE = "COMPILE";
    public static final String STAGE = "STAGE";
    public static final String ALL = "ALL";

    private GateSupport() {
    }

    public static StageContract contract(int maxAttempts, int minutes) {
        return new StageContract("P9.S1", "Make the toy code work.", "toy-agent", ModelTier.MID,
                List.of("src/main/**", "src/test/**", "build.gradle"), "toy interface", List.of(), STAGE,
                "Everything else.", maxAttempts, minutes);
    }

    public static StageContract contract() {
        return contract(3, 25);
    }

    public static String write(String path, String content) {
        JsonObject answer = new JsonObject();
        answer.addProperty("action", "write_file");
        answer.addProperty("path", path);
        answer.addProperty("content", content);
        return answer.toString();
    }

    public static String read(String path) {
        JsonObject answer = new JsonObject();
        answer.addProperty("action", "read_file");
        answer.addProperty("path", path);
        return answer.toString();
    }

    public static String runTest() {
        return "{\"action\":\"run_test\"}";
    }

    public static String done() {
        return "{\"action\":\"done\",\"summary\":\"finished\"}";
    }

    public static String dispute(String test, String reason) {
        JsonObject answer = new JsonObject();
        answer.addProperty("action", "dispute_test");
        answer.addProperty("test", test);
        answer.addProperty("reason", reason);
        return answer.toString();
    }

    /** A clock that only moves when a test moves it. */
    public static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-12-30T12:00:00Z");

        public void advance(Duration amount) {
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

    /**
     * A shell that answers by command: each command has its own queue of results, then a default
     * (pass unless set otherwise). It remembers every command it was asked to run, in order.
     */
    public static final class Shell implements TestRunner {
        private final Map<String, Deque<TestResult>> queues = new HashMap<>();
        private final Map<String, TestResult> defaults = new HashMap<>();
        public final List<String> commands = new ArrayList<>();

        public Shell failAlways(String command, String output) {
            defaults.put(command, new TestResult(1, output, false));
            return this;
        }

        public Shell failOnce(String command, String output) {
            queues.computeIfAbsent(command, k -> new ArrayDeque<>()).add(new TestResult(1, output, false));
            return this;
        }

        public Shell timeOut(String command) {
            defaults.put(command, new TestResult(-1, "", true));
            return this;
        }

        public long count(String command) {
            return commands.stream().filter(command::equals).count();
        }

        @Override
        public TestResult run(String command, Duration timeout) throws IOException {
            commands.add(command);
            Deque<TestResult> queue = queues.get(command);
            if (queue != null && !queue.isEmpty()) {
                return queue.poll();
            }
            return defaults.getOrDefault(command, new TestResult(0, "ok", false));
        }
    }
}
