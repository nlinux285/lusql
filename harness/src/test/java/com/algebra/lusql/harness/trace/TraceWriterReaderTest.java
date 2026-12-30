package com.algebra.lusql.harness.trace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.harness.gate.GateSupport.MutableClock;
import com.algebra.lusql.harness.trace.TraceWriter.Span;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * P1.S4.T1: the trace. One JSON line per action, children point at their parent, totals roll up to the
 * single root, and a reader refuses a trace that is not a proper tree.
 */
class TraceWriterReaderTest {

    @TempDir
    Path dir;

    MutableClock clock = new MutableClock();
    Path file;
    TraceWriter trace;

    @BeforeEach
    void setUp() {
        file = dir.resolve("traces/run-1.jsonl");
        trace = new TraceWriter(file, "run-1", clock);
    }

    private static String line(String id, String parent, String runId) {
        return "{\"runId\":\"" + runId + "\",\"id\":\"" + id + "\",\"parentId\":" + (parent == null ? "null" : "\"" + parent + "\"")
                + ",\"tool\":\"t\",\"agent\":\"a\",\"model\":\"m\",\"result\":\"x\",\"tokens\":1,\"costUsd\":0.0,"
                + "\"durationMs\":1,\"startedAt\":\"2026-12-30T12:00:00Z\"}";
    }

    private List<TraceEvent> readLines(String... lines) throws IOException {
        Path f = dir.resolve("handmade.jsonl");
        Files.write(f, (String.join("\n", lines) + "\n").getBytes(StandardCharsets.UTF_8));
        return TraceReader.read(f);
    }

    // ---- writing ----

    @Test
    void childrenPointAtTheirParentAndFormOneTree() throws IOException {
        Span root = trace.open(null, "stage", "agent-x", "mid");
        Span attempt = trace.open(root, "attempt", "agent-x", "mid");
        trace.event(attempt, "write_file", "agent-x", "mid", "wrote a file", 10, 0.01, 5);
        attempt.close("attempt done");
        root.close("stage done");

        List<TraceEvent> events = TraceReader.read(file);
        TraceReader.requireValid(events);
        assertEquals(3, events.size());
        TraceEvent top = TraceReader.root(events);
        assertEquals("stage", top.tool());
        assertNull(top.parentId());
        TraceEvent mid = events.stream().filter(e -> e.tool().equals("attempt")).findFirst().orElseThrow();
        TraceEvent leaf = events.stream().filter(e -> e.tool().equals("write_file")).findFirst().orElseThrow();
        assertEquals(top.id(), mid.parentId());
        assertEquals(mid.id(), leaf.parentId());
        assertEquals("run-1", leaf.runId());
        assertEquals("agent-x", leaf.agent());
        assertEquals("mid", leaf.model());
        assertEquals(5, leaf.durationMs());
    }

    @Test
    void tokensAndCostRollUpToTheRoot() throws IOException {
        Span root = trace.open(null, "stage", "a", "mid");
        Span phase = trace.open(root, "write_phase", "a", "mid");
        trace.event(phase, "write_file", "a", "mid", "r", 10, 0.25, 1);
        trace.event(phase, "done", "a", "mid", "r", 5, 0.5, 1);
        phase.close("done");
        trace.event(root, "review", "reviewer", "mid", "yes", 7, 0.125, 1);
        root.close("green");

        List<TraceEvent> events = TraceReader.read(file);
        TraceEvent top = TraceReader.root(events);
        TraceEvent phaseLine = events.stream().filter(e -> e.tool().equals("write_phase")).findFirst().orElseThrow();
        assertEquals(15, phaseLine.tokens());
        assertEquals(0.75, phaseLine.costUsd(), 1e-9);
        assertEquals(22, top.tokens());
        assertEquals(0.875, top.costUsd(), 1e-9);
    }

    @Test
    void spanDurationComesFromTheClock() throws IOException {
        Span root = trace.open(null, "stage", "a", "none");
        clock.advance(Duration.ofSeconds(3));
        root.close("ok");
        assertEquals(3000, TraceReader.root(TraceReader.read(file)).durationMs());
    }

    @Test
    void aTraceHasExactlyOneRoot() {
        trace.open(null, "stage", "a", "none");
        assertThrows(IllegalStateException.class, () -> trace.open(null, "stage", "a", "none"));
    }

    @Test
    void aSpanCannotBeClosedTwice() {
        Span root = trace.open(null, "stage", "a", "none");
        root.close("ok");
        assertThrows(IllegalStateException.class, () -> root.close("again"));
    }

    @Test
    void longResultsAreShortenedAndNewlinesFlattened() throws IOException {
        Span root = trace.open(null, "stage", "a", "none");
        trace.event(root, "read_file", "a", "none", "x".repeat(1000), 0, 0, 0);
        trace.event(root, "run_test", "a", "none", "line one\r\nline two", 0, 0, 0);
        root.close("ok");
        List<TraceEvent> events = TraceReader.read(file);
        TraceEvent shortened = events.stream().filter(e -> e.tool().equals("read_file")).findFirst().orElseThrow();
        assertEquals(TraceWriter.MAX_RESULT_CHARS + 3, shortened.result().length());
        assertTrue(shortened.result().endsWith("..."));
        TraceEvent flat = events.stream().filter(e -> e.tool().equals("run_test")).findFirst().orElseThrow();
        assertEquals("line one  line two", flat.result());
        assertEquals(events.size(), Files.readAllLines(file).size(), "one line per event, even with newlines in results");
    }

    @Test
    void aDisabledWriterRecordsNothingAndNeverFails() {
        TraceWriter off = TraceWriter.disabled();
        assertFalse(off.enabled());
        Span a = off.open(null, "stage", "a", "none");
        Span b = off.open(null, "again", "a", "none");
        off.event(a, "x", "a", "none", "r", 1, 1, 1);
        b.close("ok");
        a.close("ok");
        assertFalse(Files.exists(dir.resolve("none")));
    }

    @Test
    void linesAreAppendedNeverRewritten() throws IOException {
        Span root = trace.open(null, "stage", "a", "none");
        trace.event(root, "one", "a", "none", "r", 0, 0, 0);
        String afterFirst = Files.readString(file);
        trace.event(root, "two", "a", "none", "r", 0, 0, 0);
        assertTrue(Files.readString(file).startsWith(afterFirst));
        root.close("ok");
    }

    // ---- reading ----

    @Test
    void aProperTreeIsAccepted() throws IOException {
        List<TraceEvent> events = readLines(line("e2", "e1", "r"), line("e1", null, "r"), line("e3", "e2", "r"));
        TraceReader.requireValid(events);
        assertEquals("e1", TraceReader.root(events).id());
    }

    @Test
    void anEmptyTraceIsRefused() throws IOException {
        Path empty = dir.resolve("empty.jsonl");
        Files.write(empty, new byte[0]);
        List<TraceEvent> events = TraceReader.read(empty);
        assertThrows(TraceException.class, () -> TraceReader.requireValid(events));
        assertThrows(TraceException.class, () -> readLines(), "a blank line is not a valid trace line");
    }

    @Test
    void twoRootsAreRefused() throws IOException {
        List<TraceEvent> events = readLines(line("e1", null, "r"), line("e2", null, "r"));
        TraceException e = assertThrows(TraceException.class, () -> TraceReader.requireValid(events));
        assertTrue(e.getMessage().contains("exactly one root"));
    }

    @Test
    void noRootIsRefused() throws IOException {
        List<TraceEvent> events = readLines(line("e1", "e2", "r"), line("e2", "e1", "r"));
        assertThrows(TraceException.class, () -> TraceReader.requireValid(events));
    }

    @Test
    void aParentThatDoesNotExistIsRefused() throws IOException {
        List<TraceEvent> events = readLines(line("e1", null, "r"), line("e2", "e9", "r"));
        TraceException e = assertThrows(TraceException.class, () -> TraceReader.requireValid(events));
        assertTrue(e.getMessage().contains("parent that does not exist"));
    }

    @Test
    void aDuplicateIdIsRefused() throws IOException {
        List<TraceEvent> events = readLines(line("e1", null, "r"), line("e2", "e1", "r"), line("e2", "e1", "r"));
        TraceException e = assertThrows(TraceException.class, () -> TraceReader.requireValid(events));
        assertTrue(e.getMessage().contains("appears twice"));
    }

    @Test
    void twoRunsInOneFileAreRefused() throws IOException {
        List<TraceEvent> events = readLines(line("e1", null, "r"), line("e2", "e1", "other"));
        TraceException e = assertThrows(TraceException.class, () -> TraceReader.requireValid(events));
        assertTrue(e.getMessage().contains("mixes runs"));
    }

    @Test
    void aCycleIsRefused() throws IOException {
        List<TraceEvent> events = readLines(line("e1", null, "r"), line("e2", "e3", "r"), line("e3", "e2", "r"));
        TraceException e = assertThrows(TraceException.class, () -> TraceReader.requireValid(events));
        assertTrue(e.getMessage().contains("cycle"));
    }

    @Test
    void badLinesAreRefusedWithTheLineNumber() {
        assertThrows(TraceException.class, () -> readLines("not json"));
        assertThrows(TraceException.class, () -> readLines(line("e1", null, "r"), ""));
        assertThrows(TraceException.class, () -> readLines(line("e1", null, "r").replace("\"tool\":\"t\",", "")));
        assertThrows(TraceException.class,
                () -> readLines(line("e1", null, "r").replace("\"tokens\":1", "\"tokens\":1,\"extra\":2")));
        assertThrows(TraceException.class,
                () -> readLines(line("e1", null, "r").replace("2026-12-30T12:00:00Z", "yesterday")));
        TraceException e = assertThrows(TraceException.class, () -> readLines(line("e1", null, "r"), "{bad"));
        assertTrue(e.getMessage().contains("2"), "the message names line 2: " + e.getMessage());
    }
}
