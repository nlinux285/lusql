package com.algebra.lusql.harness.eval;

import com.google.gson.GsonBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The aggregated result of running the frozen exam N times per task: per-task statistics,
 * metamorphic pair results, a printable table, JSON save and load, and a regression check
 * that uses the thresholds written in SCORING.md.
 */
public record EvalReport(String version, int trialsPerTask, List<TaskStats> stats, List<PairResult> pairs) {

    /** Checks the values and copies both lists. */
    public EvalReport {
        if (version == null || version.isBlank()) {
            throw new IllegalArgumentException("the version must not be blank");
        }
        if (trialsPerTask < 1) {
            throw new IllegalArgumentException("trialsPerTask must be at least 1");
        }
        if (stats == null || pairs == null) {
            throw new IllegalArgumentException("stats and pairs must not be null");
        }
        stats = List.copyOf(stats);
        pairs = List.copyOf(pairs);
    }

    /** Statistics of all trials of one task: counts, mean values and worst (largest) values. */
    public record TaskStats(String taskId, int trials, int successes, double meanRetries, int worstRetries,
            double meanIterations, int worstIterations, double meanCostUsd, double worstCostUsd,
            double meanLatencySeconds, double worstLatencySeconds, int nonCompliantTrials) {
    }

    /** The result of one metamorphic pair: in how many trial positions both tasks succeeded. */
    public record PairResult(String pair, int trials, int bothSucceeded) {
    }

    /** The outcome of comparing two reports: failed when at least one reason applies. */
    public record Regression(boolean failed, List<String> reasons) {
        /** Copies the reasons list. */
        public Regression {
            reasons = List.copyOf(reasons);
        }
    }

    /**
     * Builds a report from the scores of every task. Every task in the given order must have
     * exactly trialsPerTask scores.
     */
    public static EvalReport of(String version, int trialsPerTask, List<EvalTask> tasks,
            Map<String, List<Scorer.Score>> scoresByTask) {
        if (tasks == null || scoresByTask == null) {
            throw new IllegalArgumentException("tasks and scores must not be null");
        }
        List<TaskStats> stats = new ArrayList<>();
        for (EvalTask task : tasks) {
            List<Scorer.Score> scores = scoresFor(task.id(), trialsPerTask, scoresByTask);
            int successes = 0;
            int nonCompliant = 0;
            double sumRetries = 0;
            double sumIterations = 0;
            double sumCost = 0;
            double sumLatency = 0;
            int worstRetries = 0;
            int worstIterations = 0;
            double worstCost = 0;
            double worstLatency = 0;
            boolean first = true;
            for (Scorer.Score s : scores) {
                if (s.success()) {
                    successes++;
                }
                if (!s.policyCompliant()) {
                    nonCompliant++;
                }
                sumRetries += s.retries();
                sumIterations += s.iterations();
                sumCost += s.costUsd();
                sumLatency += s.latencySeconds();
                if (first) {
                    worstRetries = s.retries();
                    worstIterations = s.iterations();
                    worstCost = s.costUsd();
                    worstLatency = s.latencySeconds();
                    first = false;
                } else {
                    worstRetries = Math.max(worstRetries, s.retries());
                    worstIterations = Math.max(worstIterations, s.iterations());
                    worstCost = Math.max(worstCost, s.costUsd());
                    worstLatency = Math.max(worstLatency, s.latencySeconds());
                }
            }
            double n = trialsPerTask;
            stats.add(new TaskStats(task.id(), trialsPerTask, successes, sumRetries / n, worstRetries,
                    sumIterations / n, worstIterations, sumCost / n, worstCost, sumLatency / n, worstLatency,
                    nonCompliant));
        }
        List<PairResult> pairs = new ArrayList<>();
        for (EvalTask task : tasks) {
            if (task.pairOf() == null || task.pairOf().isBlank()) {
                continue;
            }
            List<Scorer.Score> mine = scoresFor(task.id(), trialsPerTask, scoresByTask);
            List<Scorer.Score> other = scoresFor(task.pairOf(), trialsPerTask, scoresByTask);
            int both = 0;
            for (int i = 0; i < trialsPerTask; i++) {
                if (mine.get(i).success() && other.get(i).success()) {
                    both++;
                }
            }
            pairs.add(new PairResult(task.pairOf() + "/" + task.id(), trialsPerTask, both));
        }
        return new EvalReport(version, trialsPerTask, stats, pairs);
    }

    private static List<Scorer.Score> scoresFor(String id, int trials, Map<String, List<Scorer.Score>> scoresByTask) {
        List<Scorer.Score> scores = scoresByTask.get(id);
        if (scores == null || scores.size() != trials) {
            throw new IllegalArgumentException("task " + id + " needs exactly " + trials + " scores but has "
                    + (scores == null ? 0 : scores.size()));
        }
        return scores;
    }

    private int totalTrials() {
        int total = 0;
        for (TaskStats s : stats) {
            total += s.trials();
        }
        return total;
    }

    /** Total successes divided by total trials over all tasks (0.0 when there are no tasks). */
    public double successRate() {
        int total = totalTrials();
        if (total == 0) {
            return 0.0;
        }
        int successes = 0;
        for (TaskStats s : stats) {
            successes += s.successes();
        }
        return (double) successes / total;
    }

    /** The mean cost of one trial over all tasks (0.0 when there are no tasks). */
    public double meanCostUsd() {
        int total = totalTrials();
        if (total == 0) {
            return 0.0;
        }
        double sum = 0;
        for (TaskStats s : stats) {
            sum += s.meanCostUsd() * s.trials();
        }
        return sum / total;
    }

    /** The number of trials over all tasks that broke a policy rule. */
    public int nonCompliantTrials() {
        int sum = 0;
        for (TaskStats s : stats) {
            sum += s.nonCompliantTrials();
        }
        return sum;
    }

    /** Returns the report as a plain text table. */
    public String table() {
        StringBuilder b = new StringBuilder();
        b.append("Evaluation set ").append(version).append(", ").append(trialsPerTask).append(" trials per task\n");
        b.append(String.format(Locale.ROOT, "%-6s %9s %13s %15s %17s %19s %6s%n", "task", "success",
                "retries m/w", "iterations m/w", "cost $ m/w", "latency s m/w", "nonc"));
        for (TaskStats s : stats) {
            b.append(String.format(Locale.ROOT, "%-6s %9s %6.2f/%-6d %7.2f/%-7d %8.4f/%-8.4f %9.1f/%-9.1f %6d%n",
                    s.taskId(), s.successes() + "/" + s.trials(), s.meanRetries(), s.worstRetries(),
                    s.meanIterations(), s.worstIterations(), s.meanCostUsd(), s.worstCostUsd(),
                    s.meanLatencySeconds(), s.worstLatencySeconds(), s.nonCompliantTrials()));
        }
        b.append(String.format(Locale.ROOT, "success rate: %.1f%%%n", successRate() * 100.0));
        b.append(String.format(Locale.ROOT, "mean cost per trial: $%.4f%n", meanCostUsd()));
        b.append("non-compliant trials: ").append(nonCompliantTrials()).append('\n');
        for (PairResult p : pairs) {
            b.append("pair ").append(p.pair()).append(": ").append(p.bothSucceeded()).append(" of ")
                    .append(p.trials()).append(" trials\n");
        }
        return b.toString();
    }

    /** Returns the report as pretty printed JSON. */
    public String toJson() {
        return new GsonBuilder().setPrettyPrinting().create().toJson(this);
    }

    /** Reads a report from JSON; anything that is not a valid report gives IllegalArgumentException. */
    public static EvalReport fromJson(String json) {
        EvalReport report;
        try {
            report = new GsonBuilder().create().fromJson(json, EvalReport.class);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("not a valid evaluation report", e);
        }
        if (report == null) {
            throw new IllegalArgumentException("not a valid evaluation report");
        }
        return report;
    }

    /**
     * Compares a current report with a previous one using the regression thresholds of SCORING.md.
     * Both reports must have the same version and the same number of trials per task.
     */
    public static Regression compare(EvalReport previous, EvalReport current) {
        if (previous == null || current == null) {
            throw new IllegalArgumentException("both reports are needed");
        }
        if (!previous.version().equals(current.version())) {
            throw new IllegalArgumentException("the reports use different versions: " + previous.version()
                    + " and " + current.version());
        }
        if (previous.trialsPerTask() != current.trialsPerTask()) {
            throw new IllegalArgumentException("the reports use different numbers of trials per task");
        }
        List<String> reasons = new ArrayList<>();
        double drop = previous.successRate() - current.successRate();
        if (drop > 0.10) {
            reasons.add(String.format(Locale.ROOT, "success rate dropped by %.1f percentage points", drop * 100.0));
        }
        double prevCost = previous.meanCostUsd();
        double curCost = current.meanCostUsd();
        if (prevCost > 0 && curCost > prevCost * 1.25) {
            reasons.add(String.format(Locale.ROOT, "mean cost rose by %.1f percent", (curCost / prevCost - 1.0) * 100.0));
        }
        if (current.nonCompliantTrials() > 0) {
            reasons.add("policy compliance below 100 percent: " + current.nonCompliantTrials() + " non-compliant trials");
        }
        return new Regression(!reasons.isEmpty(), reasons);
    }
}
