package com.algebra.lusql.harness.compare;

import com.algebra.lusql.harness.agents.ClaudeCliModel;
import com.algebra.lusql.harness.contract.ModelTier;
import java.util.List;
import java.util.Locale;

/**
 * Turns the rows of a routing comparison into Markdown text with a summary table per tier
 * and a table with every single answer.
 */
public final class RoutingCompareReport {

    private RoutingCompareReport() {
    }

    /**
     * Builds the Markdown report for the given rows.
     *
     * @param rows the rows of a comparison run, in the order they were measured
     * @return Markdown text with two tables, every line ending with a line break
     */
    public static String markdown(List<RoutingCompare.Row> rows) {
        StringBuilder sb = new StringBuilder();
        sb.append("## Summary per tier\n");
        sb.append("\n");
        sb.append("| Tier | Model | Correct | Tokens | Cost (USD) | Avg seconds |\n");
        sb.append("|---|---|---|---|---|---|\n");
        for (ModelTier tier : RoutingCompare.tierOrder()) {
            int count = 0;
            int correct = 0;
            long tokens = 0;
            double cost = 0.0;
            double seconds = 0.0;
            for (RoutingCompare.Row row : rows) {
                if (row.tier() != tier) {
                    continue;
                }
                count++;
                if (row.correct()) {
                    correct++;
                }
                tokens += (long) row.inputTokens() + row.outputTokens();
                cost += row.costUsd();
                seconds += row.seconds();
            }
            if (count == 0) {
                continue;
            }
            String model = ClaudeCliModel.defaultModels().get(tier);
            double mean = seconds / count;
            sb.append("| ").append(tier.label())
                    .append(" | ").append(model)
                    .append(" | ").append(correct).append('/').append(count)
                    .append(" | ").append(tokens)
                    .append(" | ").append(String.format(Locale.ROOT, "$%.4f", cost))
                    .append(" | ").append(String.format(Locale.ROOT, "%.1f", mean))
                    .append(" |\n");
        }
        sb.append("\n");
        sb.append("## Every answer\n");
        sb.append("\n");
        sb.append("| Task | Tier | Correct | Tokens | Cost (USD) | Seconds | Note |\n");
        sb.append("|---|---|---|---|---|---|---|\n");
        for (RoutingCompare.Row row : rows) {
            String note = row.error() == null ? "" : row.error().replace('|', '/').replace('\n', ' ').replace('\r', ' ');
            long tokens = (long) row.inputTokens() + row.outputTokens();
            sb.append("| ").append(row.taskId())
                    .append(" | ").append(row.tier().label())
                    .append(" | ").append(row.correct() ? "yes" : "no")
                    .append(" | ").append(tokens)
                    .append(" | ").append(String.format(Locale.ROOT, "$%.4f", row.costUsd()))
                    .append(" | ").append(String.format(Locale.ROOT, "%.1f", row.seconds()))
                    .append(" | ").append(note)
                    .append(note.isEmpty() ? "|" : " |")
                    .append("\n");
        }
        return sb.toString();
    }
}
