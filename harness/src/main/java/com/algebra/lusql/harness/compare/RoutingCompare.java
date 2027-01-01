package com.algebra.lusql.harness.compare;

import com.algebra.lusql.harness.agents.ModelAdapter;
import com.algebra.lusql.harness.agents.ModelFailureException;
import com.algebra.lusql.harness.agents.ModelReply;
import com.algebra.lusql.harness.contract.ModelTier;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Asks every model tier every toy task once and records correctness, tokens, cost and time.
 */
public final class RoutingCompare {

    private RoutingCompare() {
    }

    /**
     * One measured answer of one tier to one task.
     *
     * @param taskId       the task id
     * @param tier         the model tier that was asked
     * @param correct      true when the answer passed the exact check
     * @param inputTokens  input tokens of the reply, 0 on failure
     * @param outputTokens output tokens of the reply, 0 on failure
     * @param costUsd      cost of the reply in dollars, 0 on failure
     * @param seconds      time the call took in seconds
     * @param error        the failure message, or null when an answer arrived
     */
    public record Row(String taskId, ModelTier tier, boolean correct, int inputTokens, int outputTokens,
                      double costUsd, double seconds, String error) {
    }

    /**
     * Returns the order in which the tiers are compared: light, mid, strong.
     *
     * @return the tier order
     */
    public static List<ModelTier> tierOrder() {
        return List.of(ModelTier.LIGHT, ModelTier.MID, ModelTier.STRONG);
    }

    /**
     * Runs the comparison. A model failure becomes a row with a note and never stops the run.
     *
     * @param model the model to ask
     * @param tasks the tasks in order
     * @param tiers the tiers in order
     * @param clock the clock used to measure time
     * @return one row per tier and task, tiers outer, tasks inner
     */
    public static List<Row> run(ModelAdapter model, List<CompareTask> tasks, List<ModelTier> tiers, Clock clock) {
        List<Row> rows = new ArrayList<>();
        for (ModelTier tier : tiers) {
            for (CompareTask task : tasks) {
                Instant start = clock.instant();
                try {
                    ModelReply reply = model.ask(tier, task.prompt());
                    double seconds = secondsBetween(start, clock.instant());
                    rows.add(new Row(task.id(), tier, task.isCorrect(reply.text()),
                            (int) reply.inputTokens(), (int) reply.outputTokens(),
                            reply.costUsd(), seconds, null));
                } catch (ModelFailureException e) {
                    double seconds = secondsBetween(start, clock.instant());
                    String message = e.getMessage() == null ? "model failure" : e.getMessage();
                    rows.add(new Row(task.id(), tier, false, 0, 0, 0.0, seconds, message));
                }
            }
        }
        return rows;
    }

    private static double secondsBetween(Instant a, Instant b) {
        return Duration.between(a, b).toNanos() / 1_000_000_000.0;
    }
}
