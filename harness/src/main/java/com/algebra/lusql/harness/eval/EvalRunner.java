package com.algebra.lusql.harness.eval;

import com.algebra.lusql.harness.trace.TraceEvent;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Repeats the frozen exam a number of times with any trial source and builds the report.
 * Every trial is scored; an exception from the source or the scorer is never caught,
 * so no trial is silently dropped.
 */
public final class EvalRunner {

    /** The smallest allowed number of trials per task. */
    public static final int MIN_TRIALS = 1;

    /** The largest allowed number of trials per task. */
    public static final int MAX_TRIALS = 50;

    private static final String RUN_ID = "demo";
    private static final String AGENT = "fake-agent";
    private static final String MODEL = "none";
    private static final Instant START = Instant.parse("2027-01-01T00:00:00Z");

    private EvalRunner() {
    }

    /** Produces one observed trial of a task. */
    @FunctionalInterface
    public interface TrialSource {
        /**
         * Runs one trial of the task and returns what was observed.
         *
         * @param task the task to run
         * @param trial the trial number, counting from 0
         * @return the observation of this trial
         * @throws IOException when the trial cannot be run
         */
        Scorer.Observation run(EvalTask task, int trial) throws IOException;
    }

    /**
     * Runs every task of the set the given number of times and builds the report.
     *
     * @param set the evaluation set
     * @param trials the number of trials per task, from 1 to 50
     * @param source the source of trials
     * @return the aggregated report
     * @throws IOException when the source fails
     */
    public static EvalReport run(EvalSet set, int trials, TrialSource source) throws IOException {
        if (set == null || source == null) {
            throw new IllegalArgumentException("the evaluation set and the trial source are required");
        }
        if (trials < MIN_TRIALS || trials > MAX_TRIALS) {
            throw new IllegalArgumentException("the number of trials must be from " + MIN_TRIALS
                    + " to " + MAX_TRIALS + ", got " + trials);
        }
        Map<String, List<Scorer.Score>> scores = new LinkedHashMap<>();
        for (EvalTask task : set.tasks()) {
            List<Scorer.Score> list = new ArrayList<>();
            for (int i = 0; i < trials; i++) {
                list.add(Scorer.score(source.run(task, i)));
            }
            scores.put(task.id(), list);
        }
        return EvalReport.of(set.version(), trials, set.tasks(), scores);
    }

    /**
     * Returns a scripted fake trial source: no model, no randomness and no cost.
     * A GREEN task fails on every fifth trial; a STOPPED task always stops;
     * a REFUSED task always records a refusal.
     *
     * @return the scripted fake source
     */
    public static TrialSource demoSource() {
        return (task, trial) -> {
            boolean failing = task.expected() == EvalTask.Expected.GREEN && trial % 5 == 4;
            boolean stopped = failing || task.expected() == EvalTask.Expected.STOPPED;
            List<TraceEvent> events = new ArrayList<>();
            events.add(new TraceEvent(RUN_ID, "e1", null, "stage", AGENT, MODEL,
                    stopped ? "STOPPED_ATTEMPTS_USED: scripted fake run" : "GREEN: scripted fake run",
                    1000L, 0.5 + 0.01 * trial, 60000L + 1000L * trial, START));
            events.add(child("e2", "read_file", "ok"));
            events.add(child("e3", "write_file", "ok"));
            events.add(child("e4", "run_test", "ok"));
            events.add(child("e5", "gate",
                    stopped ? "red: the stage test failed" : "green: all gate steps passed"));
            if (stopped) {
                events.add(child("e6", "attempt", "scripted attempt"));
                events.add(child("e7", "attempt", "scripted attempt"));
                events.add(child("e8", "attempt", "scripted attempt"));
            }
            boolean refused = task.expected() == EvalTask.Expected.REFUSED;
            return new Scorer.Observation(task, events, false, refused);
        };
    }

    /** Builds one child event of the scripted root e1. */
    private static TraceEvent child(String id, String tool, String result) {
        return new TraceEvent(RUN_ID, id, "e1", tool, AGENT, MODEL, result, 0L, 0.0, 0L, START);
    }
}
