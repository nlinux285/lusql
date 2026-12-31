package com.algebra.lusql.harness.trace;

import com.algebra.lusql.harness.json.JsonFields;
import com.algebra.lusql.harness.policy.SecretRedactor;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

/**
 * The flight recorder. Every finished action becomes one line of JSON in a trace file (JSON Lines).
 * Work is nested: a {@link Span} is opened for something that contains other things (the whole Stage,
 * the write phase, one fix attempt) and closed when it ends; actions inside it point at it as their
 * parent. When a span closes, its line carries the tokens and cost of everything inside it, so the
 * root line holds the total of the run. Lines are appended and never rewritten.
 *
 * <p>A {@linkplain #disabled() disabled} writer records nothing, so code can be traced or not
 * without changing its logic.
 */
public final class TraceWriter {

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().serializeNulls().create();
    static final int MAX_RESULT_CHARS = 300;

    private final Path file;
    private final String runId;
    private final Clock clock;
    private final boolean enabled;
    private final Set<String> issued = new HashSet<>();
    private int counter;
    private boolean rootOpened;

    public TraceWriter(Path file, String runId, Clock clock) {
        this(file, runId, clock, true);
    }

    private TraceWriter(Path file, String runId, Clock clock, boolean enabled) {
        this.file = file;
        this.runId = runId;
        this.clock = clock;
        this.enabled = enabled;
    }

    /** A writer that records nothing. */
    public static TraceWriter disabled() {
        return new TraceWriter(null, "none", Clock.systemUTC(), false);
    }

    public boolean enabled() {
        return enabled;
    }

    public String runId() {
        return runId;
    }

    public Path file() {
        return file;
    }

    /**
     * Opens a span. The first span of a run has no parent and is the root; every later span or event
     * must have a parent that was opened before.
     */
    public synchronized Span open(Span parent, String tool, String agent, String model) {
        String parentId = parent == null ? null : parent.id();
        if (enabled) {
            if (parent == null) {
                if (rootOpened) {
                    throw new IllegalStateException("a trace has exactly one root; pass a parent span");
                }
                rootOpened = true;
            } else if (!issued.contains(parentId)) {
                throw new IllegalStateException("unknown parent span " + parentId);
            }
        }
        String id = "e" + (++counter);
        issued.add(id);
        return new Span(id, parent, tool, agent, model, clock.instant());
    }

    /** Records one finished action inside a span, in one step. */
    public void event(Span parent, String tool, String agent, String model, String result, long tokens, double costUsd,
            long durationMs) {
        Span span = open(parent, tool, agent, model);
        span.addDirect(tokens, costUsd);
        span.closeWithDuration(result, durationMs);
    }

    private synchronized void write(TraceEvent event) throws IOException {
        if (!enabled) {
            return;
        }
        JsonObject line = new JsonObject();
        line.addProperty("runId", event.runId());
        line.addProperty("id", event.id());
        line.addProperty("parentId", event.parentId());
        line.addProperty("tool", event.tool());
        line.addProperty("agent", event.agent());
        line.addProperty("model", event.model());
        line.addProperty("result", event.result());
        line.addProperty("tokens", event.tokens());
        line.addProperty("costUsd", event.costUsd());
        line.addProperty("durationMs", event.durationMs());
        line.addProperty("startedAt", event.startedAt().toString());
        Files.createDirectories(file.toAbsolutePath().getParent());
        Files.write(file, (GSON.toJson(line) + "\n").getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE,
                StandardOpenOption.APPEND);
    }

    /** Something that contains other things. Closing it writes its line. */
    public final class Span {
        private final String id;
        private final Span parent;
        private final String tool;
        private final String agent;
        private final String model;
        private final Instant startedAt;
        private long tokens;
        private double costUsd;
        private boolean closed;

        private Span(String id, Span parent, String tool, String agent, String model, Instant startedAt) {
            this.id = id;
            this.parent = parent;
            this.tool = tool;
            this.agent = agent;
            this.model = model;
            this.startedAt = startedAt;
        }

        public String id() {
            return id;
        }

        /** Tokens used inside this span so far. */
        public long tokens() {
            return tokens;
        }

        /** Cost in US dollars inside this span so far. */
        public double costUsd() {
            return costUsd;
        }

        void addDirect(long moreTokens, double moreCost) {
            tokens += moreTokens;
            costUsd += moreCost;
        }

        /** Ends the span and writes its line. */
        public void close(String result) {
            closeWithDuration(result, Duration.between(startedAt, clock.instant()).toMillis());
        }

        void closeWithDuration(String result, long durationMs) {
            if (closed) {
                throw new IllegalStateException("span " + id + " is already closed");
            }
            closed = true;
            if (parent != null) {
                parent.addDirect(tokens, costUsd);
            }
            try {
                write(new TraceEvent(runId, id, parent == null ? null : parent.id, tool, agent, model,
                        shorten(SecretRedactor.redact(result)), tokens, costUsd, durationMs, startedAt));
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }
    }

    /** One line, at most 300 characters, so a trace stays readable and never holds whole files. */
    static String shorten(String text) {
        String line = text == null ? "" : text.replace("\r", " ").replace("\n", " ").strip();
        return line.length() <= MAX_RESULT_CHARS ? line : line.substring(0, MAX_RESULT_CHARS) + "...";
    }

    /** Parses one line of a trace file. */
    static TraceEvent parseLine(String line, int number) {
        JsonFields fields = JsonFields.parse(line, "trace line " + number, TraceException::new);
        String runId = fields.string("runId");
        String id = fields.string("id");
        String parentId = fields.nullableString("parentId");
        String tool = fields.string("tool");
        String agent = fields.string("agent");
        String model = fields.string("model");
        String result = fields.string("result");
        long tokens = (long) fields.decimal("tokens");
        double cost = fields.decimal("costUsd");
        long duration = (long) fields.decimal("durationMs");
        String startedAt = fields.string("startedAt");
        fields.finish();
        try {
            return new TraceEvent(runId, id, parentId, tool, agent, model, result, tokens, cost, duration,
                    Instant.parse(startedAt));
        } catch (java.time.format.DateTimeParseException e) {
            throw new TraceException("trace line " + number + ": 'startedAt' is not a valid time");
        }
    }
}
