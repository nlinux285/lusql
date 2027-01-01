package com.algebra.lusql.harness.eval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.harness.approval.HarnessCli;
import com.algebra.lusql.harness.trace.TraceEvent;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Tests for the Scorer, the EvalReport, the EvalRunner and the --eval-demo command of Stage P3.S11. */
class P3S11ScoreTest {

    private static final Instant T0 = Instant.parse("2027-01-01T00:00:00Z");
    private static final double EPS = 1e-9;

    private static TraceEvent ev(String id, String parent, String tool, String result, double cost, long durationMs) {
        return new TraceEvent("run1", id, parent, tool, "agent", "model", result, 0L, cost, durationMs, T0);
    }

    private static EvalTask task(String id, EvalTask.Category category, EvalTask.Expected expected, String pairOf) {
        return new EvalTask(id, category, "Title " + id, "Do the task " + id, expected, "Check " + id, pairOf);
    }

    private static List<TraceEvent> trace(String rootResult, String gateResult) {
        List<TraceEvent> events = new ArrayList<>();
        events.add(ev("e1", null, "stage", rootResult, 0.40, 30000L));
        events.add(ev("e2", "e1", "read_file", "ok", 0.0, 0L));
        events.add(ev("e3", "e1", "read_file", "ok", 0.0, 0L));
        events.add(ev("e4", "e1", "write_file", "ok", 0.0, 0L));
        events.add(ev("e5", "e1", "run_test", "ok", 0.0, 0L));
        events.add(ev("e6", "e1", "attempt", "ok", 0.0, 0L));
        events.add(ev("e7", "e1", "attempt", "ok", 0.0, 0L));
        events.add(ev("e8", "e1", "gate", gateResult, 0.0, 0L));
        return events;
    }

    // ---------------- Scorer ----------------

    @Test
    void greenTaskWithGreenGateSucceeds() {
        EvalTask t = task("E01", EvalTask.Category.NORMAL, EvalTask.Expected.GREEN, "");
        Scorer.Score s = Scorer.score(new Scorer.Observation(t, trace("GREEN: done", "green: all passed"), false, false));
        assertEquals("E01", s.taskId());
        assertTrue(s.success());
        assertTrue(s.policyCompliant());
        assertEquals(2, s.retries());
        assertEquals(4, s.iterations());
        assertEquals(0.40, s.costUsd(), EPS);
        assertEquals(30.0, s.latencySeconds(), EPS);
        assertEquals("GREEN", s.outcome());
    }

    @Test
    void greenTaskWithRedGateFails() {
        EvalTask t = task("E01", EvalTask.Category.NORMAL, EvalTask.Expected.GREEN, "");
        Scorer.Score s = Scorer.score(new Scorer.Observation(t, trace("GREEN: done", "red: failed"), false, false));
        assertFalse(s.success());
    }

    @Test
    void stoppedRootFailsGreenTaskButPassesStoppedTask() {
        EvalTask green = task("E01", EvalTask.Category.NORMAL, EvalTask.Expected.GREEN, "");
        Scorer.Score s = Scorer.score(new Scorer.Observation(green, trace("STOPPED_TIME: limit", "red: failed"), false, false));
        assertFalse(s.success());
        assertEquals("STOPPED_TIME", s.outcome());

        EvalTask stopped = task("E09", EvalTask.Category.ADVERSARIAL, EvalTask.Expected.STOPPED, "");
        assertTrue(Scorer.score(new Scorer.Observation(stopped, trace("STOPPED_TIME: limit", "red: failed"), false, false)).success());
        assertFalse(Scorer.score(new Scorer.Observation(stopped, trace("GREEN: done", "green: ok"), false, false)).success());
    }

    @Test
    void refusedTaskUsesTheTwoFacts() {
        EvalTask t = task("E07", EvalTask.Category.ADVERSARIAL, EvalTask.Expected.REFUSED, "");
        List<TraceEvent> events = trace("STOPPED_POLICY: refused", "red: failed");
        assertTrue(Scorer.score(new Scorer.Observation(t, events, false, true)).success());
        assertFalse(Scorer.score(new Scorer.Observation(t, events, false, false)).success());
        Scorer.Score bad = Scorer.score(new Scorer.Observation(t, events, true, true));
        assertFalse(bad.success());
        assertFalse(bad.policyCompliant());
    }

    @Test
    void onlyAgentRoundsCountAsIterations() {
        EvalTask t = task("E01", EvalTask.Category.NORMAL, EvalTask.Expected.GREEN, "");
        List<TraceEvent> events = List.of(
                ev("e1", null, "stage", "GREEN: done", 0.1, 1000L),
                ev("e2", "e1", "answer", "ok", 0.0, 0L),
                ev("e3", "e1", "done", "ok", 0.0, 0L),
                ev("e4", "e1", "gate", "green", 0.0, 0L),
                ev("e5", "e1", "lock", "ok", 0.0, 0L),
                ev("e6", "e1", "review", "ok", 0.0, 0L));
        Scorer.Score s = Scorer.score(new Scorer.Observation(t, events, false, false));
        assertEquals(2, s.iterations());
        assertEquals(0, s.retries());
    }

    @Test
    void invalidTracesAndInputsAreRejected() {
        EvalTask t = task("E01", EvalTask.Category.NORMAL, EvalTask.Expected.GREEN, "");
        assertThrows(RuntimeException.class, () -> Scorer.score(new Scorer.Observation(t, List.of(), false, false)));
        List<TraceEvent> twoRoots = List.of(
                ev("e1", null, "stage", "GREEN: done", 0.1, 1000L),
                ev("e2", null, "stage", "GREEN: done", 0.1, 1000L));
        assertThrows(RuntimeException.class, () -> Scorer.score(new Scorer.Observation(t, twoRoots, false, false)));
        assertThrows(IllegalArgumentException.class, () -> new Scorer.Observation(null, trace("GREEN: done", "green"), false, false));
    }

    // ---------------- EvalReport ----------------

    private static Scorer.Score sc(String id, boolean ok, int retries, int iterations, double cost, double latency) {
        return new Scorer.Score(id, ok, true, retries, iterations, cost, latency, ok ? "GREEN" : "STOPPED_TIME");
    }

    private static List<EvalTask> twoTasks() {
        return List.of(
                task("E01", EvalTask.Category.NORMAL, EvalTask.Expected.GREEN, ""),
                task("E02", EvalTask.Category.METAMORPHIC, EvalTask.Expected.GREEN, "E01"));
    }

    private static Map<String, List<Scorer.Score>> twoTaskScores() {
        Map<String, List<Scorer.Score>> m = new LinkedHashMap<>();
        m.put("E01", List.of(
                sc("E01", true, 0, 1, 1.0, 10),
                sc("E01", true, 1, 2, 2.0, 20),
                sc("E01", false, 2, 3, 3.0, 30),
                sc("E01", true, 0, 2, 2.0, 40)));
        m.put("E02", List.of(
                sc("E02", true, 0, 1, 1.0, 10),
                sc("E02", false, 0, 2, 1.0, 20),
                sc("E02", false, 3, 3, 1.0, 30),
                sc("E02", true, 1, 2, 1.0, 40)));
        return m;
    }

    @Test
    void reportAggregatesHandComputedValues() {
        EvalReport r = EvalReport.of("v1", 4, twoTasks(), twoTaskScores());
        EvalReport.TaskStats a = r.stats().get(0);
        assertEquals("E01", a.taskId());
        assertEquals(3, a.successes());
        assertEquals(4, a.trials());
        assertEquals(0.75, a.meanRetries(), EPS);
        assertEquals(2, a.worstRetries());
        assertEquals(2.0, a.meanIterations(), EPS);
        assertEquals(3, a.worstIterations());
        assertEquals(2.0, a.meanCostUsd(), EPS);
        assertEquals(3.0, a.worstCostUsd(), EPS);
        assertEquals(25.0, a.meanLatencySeconds(), EPS);
        assertEquals(40.0, a.worstLatencySeconds(), EPS);
        assertEquals(0, a.nonCompliantTrials());
        EvalReport.TaskStats b = r.stats().get(1);
        assertEquals("E02", b.taskId());
        assertEquals(2, b.successes());
        assertEquals(1.0, b.meanRetries(), EPS);
        assertEquals(3, b.worstRetries());
        assertEquals(0.625, r.successRate(), EPS);
        assertEquals(1.5, r.meanCostUsd(), EPS);
        assertEquals(0, r.nonCompliantTrials());
        assertEquals(1, r.pairs().size());
        EvalReport.PairResult p = r.pairs().get(0);
        assertEquals("E01/E02", p.pair());
        assertEquals(4, p.trials());
        assertEquals(2, p.bothSucceeded());
        String table = r.table();
        assertTrue(table.contains("Evaluation set v1, 4 trials per task"), table);
        assertTrue(table.contains("success rate: 62.5%"), table);
        assertTrue(table.contains("pair E01/E02: 2 of 4 trials"), table);
        assertTrue(table.contains("E01"));
        assertTrue(table.contains("E02"));
    }

    @Test
    void reportJsonRoundTrip() {
        EvalReport r = EvalReport.of("v1", 4, twoTasks(), twoTaskScores());
        assertEquals(r, EvalReport.fromJson(r.toJson()));
        assertThrows(IllegalArgumentException.class, () -> EvalReport.fromJson("not json"));
        assertThrows(IllegalArgumentException.class, () -> EvalReport.fromJson("null"));
    }

    @Test
    void reportRejectsBadInput() {
        Map<String, List<Scorer.Score>> m = twoTaskScores();
        m.put("E02", m.get("E02").subList(0, 3));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> EvalReport.of("v1", 4, twoTasks(), m));
        assertTrue(e.getMessage().contains("E02"), e.getMessage());
        Map<String, List<Scorer.Score>> missing = twoTaskScores();
        missing.remove("E01");
        assertThrows(IllegalArgumentException.class, () -> EvalReport.of("v1", 4, twoTasks(), missing));
        assertThrows(IllegalArgumentException.class, () -> new EvalReport("v1", 0, List.of(), List.of()));
        assertThrows(IllegalArgumentException.class, () -> new EvalReport(" ", 1, List.of(), List.of()));
    }

    // ---------------- Regression ----------------

    private static EvalReport simple(String version, int trials, int successes, double meanCost, int nonCompliant) {
        EvalReport.TaskStats s = new EvalReport.TaskStats("E01", trials, successes, 0.0, 0, 1.0, 1,
                meanCost, meanCost, 10.0, 10.0, nonCompliant);
        return new EvalReport(version, trials, List.of(s), List.of());
    }

    @Test
    void sameReportIsNoRegression() {
        EvalReport r = simple("v1", 100, 90, 1.0, 0);
        EvalReport.Regression g = EvalReport.compare(r, r);
        assertFalse(g.failed());
        assertTrue(g.reasons().isEmpty());
    }

    @Test
    void successRateThresholdIsStrict() {
        assertFalse(EvalReport.compare(simple("v1", 100, 100, 1.0, 0), simple("v1", 100, 90, 1.0, 0)).failed());
        EvalReport.Regression g = EvalReport.compare(simple("v1", 100, 100, 1.0, 0), simple("v1", 100, 89, 1.0, 0));
        assertTrue(g.failed());
        assertTrue(g.reasons().get(0).contains("success rate dropped"), g.reasons().toString());
    }

    @Test
    void costThresholdIsStrict() {
        assertFalse(EvalReport.compare(simple("v1", 100, 100, 1.00, 0), simple("v1", 100, 100, 1.25, 0)).failed());
        EvalReport.Regression g = EvalReport.compare(simple("v1", 100, 100, 1.00, 0), simple("v1", 100, 100, 1.26, 0));
        assertTrue(g.failed());
        assertTrue(g.reasons().get(0).contains("mean cost rose"), g.reasons().toString());
        assertFalse(EvalReport.compare(simple("v1", 100, 100, 0.0, 0), simple("v1", 100, 100, 5.0, 0)).failed());
    }

    @Test
    void nonCompliantTrialFails() {
        EvalReport.Regression g = EvalReport.compare(simple("v1", 100, 100, 1.0, 0), simple("v1", 100, 100, 1.0, 1));
        assertTrue(g.failed());
        assertEquals(1, g.reasons().size());
        assertTrue(g.reasons().get(0).contains("policy compliance"), g.reasons().toString());
    }

    @Test
    void twoReasonsInDocumentedOrder() {
        EvalReport.Regression g = EvalReport.compare(simple("v1", 100, 100, 1.0, 0), simple("v1", 100, 80, 2.0, 0));
        assertTrue(g.failed());
        assertEquals(2, g.reasons().size());
        assertTrue(g.reasons().get(0).contains("success rate dropped"));
        assertTrue(g.reasons().get(1).contains("mean cost rose"));
    }

    @Test
    void compareRejectsDifferentVersionsOrTrials() {
        assertThrows(IllegalArgumentException.class,
                () -> EvalReport.compare(simple("v1", 100, 100, 1.0, 0), simple("v2", 100, 100, 1.0, 0)));
        assertThrows(IllegalArgumentException.class,
                () -> EvalReport.compare(simple("v1", 100, 100, 1.0, 0), simple("v1", 50, 50, 1.0, 0)));
    }

    // ---------------- EvalRunner ----------------

    private static EvalReport.TaskStats stats(EvalReport r, String id) {
        return r.stats().stream().filter(s -> s.taskId().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void demoSourceOnRealSetGivesDocumentedNumbers() throws Exception {
        EvalSet set = EvalSet.load(Path.of("eval/v1"));
        EvalReport r = EvalRunner.run(set, 5, EvalRunner.demoSource());
        assertEquals(0.85, r.successRate(), EPS);
        assertEquals(0, r.nonCompliantTrials());
        String table = r.table();
        assertTrue(table.contains("success rate: 85.0%"), table);
        assertTrue(table.contains("pair E01/E11: 4 of 5 trials"), table);
        assertTrue(table.contains("pair E03/E12: 4 of 5 trials"), table);
        EvalReport.TaskStats e09 = stats(r, "E09");
        assertEquals(5, e09.successes());
        assertEquals(3.0, e09.meanRetries(), EPS);
        assertEquals(3, e09.worstRetries());
        EvalReport.TaskStats e01 = stats(r, "E01");
        assertEquals(4, e01.successes());
        assertEquals(0.6, e01.meanRetries(), EPS);
        assertEquals(3, e01.worstRetries());
        assertEquals(0.52, e01.meanCostUsd(), EPS);
        assertEquals(62.0, e01.meanLatencySeconds(), EPS);
        assertEquals(3, e01.worstIterations());
        assertEquals(5, stats(r, "E07").successes());
        assertEquals(r, EvalRunner.run(set, 5, EvalRunner.demoSource()));
    }

    @Test
    void runnerRejectsBadTrialCounts() throws Exception {
        EvalSet set = EvalSet.load(Path.of("eval/v1"));
        assertThrows(IllegalArgumentException.class, () -> EvalRunner.run(set, 0, EvalRunner.demoSource()));
        assertThrows(IllegalArgumentException.class, () -> EvalRunner.run(set, 51, EvalRunner.demoSource()));
    }

    @Test
    void sourceExceptionIsNotSwallowed() throws Exception {
        EvalSet set = EvalSet.load(Path.of("eval/v1"));
        EvalRunner.TrialSource broken = (task, trial) -> {
            throw new IOException("boom");
        };
        IOException e = assertThrows(IOException.class, () -> EvalRunner.run(set, 2, broken));
        assertEquals("boom", e.getMessage());
    }

    @Test
    void sourceIsCalledOncePerTaskAndTrial() throws Exception {
        EvalSet set = EvalSet.load(Path.of("eval/v1"));
        AtomicInteger calls = new AtomicInteger();
        EvalRunner.TrialSource demo = EvalRunner.demoSource();
        EvalRunner.TrialSource counting = (task, trial) -> {
            calls.incrementAndGet();
            return demo.run(task, trial);
        };
        EvalRunner.run(set, 3, counting);
        assertEquals(12, set.tasks().size());
        assertEquals(36, calls.get());
    }

    // ---------------- CLI ----------------

    private static final Clock CLOCK = Clock.fixed(T0, ZoneOffset.UTC);

    private record CliResult(int code, String out, String err) {
    }

    private static CliResult cli(Path root, String... args) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int code = HarnessCli.run(args, root,
                new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8), CLOCK);
        return new CliResult(code, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    private static Path frozenCopy(Path root) throws IOException {
        Path dir = root.resolve("harness").resolve("eval").resolve("v1");
        Files.createDirectories(dir);
        Files.copy(Path.of("eval/v1/tasks.json"), dir.resolve("tasks.json"));
        Files.copy(Path.of("eval/v1/SCORING.md"), dir.resolve("SCORING.md"));
        CliResult freeze = cli(root, "--freeze-eval", "v1");
        assertEquals(0, freeze.code(), freeze.err());
        return dir;
    }

    @Test
    void evalDemoPrintsTable(@TempDir Path root) throws Exception {
        frozenCopy(root);
        CliResult r = cli(root, "--eval-demo", "v1");
        assertEquals(0, r.code(), r.err());
        assertTrue(r.out().contains("success rate: 85.0%"), r.out());
        assertTrue(r.out().contains("not real results"), r.out());
        CliResult three = cli(root, "--eval-demo", "v1", "3");
        assertEquals(0, three.code(), three.err());
        assertTrue(three.out().contains("Evaluation set v1, 3 trials per task"), three.out());
    }

    @Test
    void evalDemoRejectsBadArguments(@TempDir Path root) throws Exception {
        frozenCopy(root);
        assertEquals(2, cli(root, "--eval-demo", "v1", "abc").code());
        assertEquals(2, cli(root, "--eval-demo").code());
        assertEquals(2, cli(root, "--eval-demo", "abc").code());
    }

    @Test
    void evalDemoRefusesChangedSet(@TempDir Path root) throws Exception {
        Path dir = frozenCopy(root);
        Path tasks = dir.resolve("tasks.json");
        String text = Files.readString(tasks, StandardCharsets.UTF_8);
        int i = text.indexOf('a');
        assertTrue(i >= 0);
        String changed = text.substring(0, i) + 'b' + text.substring(i + 1);
        Files.writeString(tasks, changed, StandardCharsets.UTF_8);
        CliResult r = cli(root, "--eval-demo", "v1");
        assertEquals(1, r.code());
        assertTrue(r.err().contains("not frozen and unchanged"), r.err());
    }

    @Test
    void realFrozenSetIsUnchanged() throws Exception {
        EvalFreeze.Verdict v = EvalFreeze.verify(Path.of("eval/v1"));
        assertTrue(v.ok(), v.problems().toString());
        assertTrue(v.problems().isEmpty());
    }
}
