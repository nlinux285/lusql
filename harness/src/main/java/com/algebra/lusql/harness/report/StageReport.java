package com.algebra.lusql.harness.report;

import com.algebra.lusql.harness.contract.StageContract;
import com.algebra.lusql.harness.gate.StageResult;
import com.algebra.lusql.harness.gate.StageResult.AttemptRecord;
import com.algebra.lusql.harness.trace.TraceEvent;
import java.util.Locale;
import java.util.Set;

/**
 * Writes the Stage report in the format CLAUDE.md demands. A pure function: the same inputs always give
 * the same text, and it touches no file. Every number in it comes from the run's result and trace, so the
 * report cannot say something the run did not do.
 */
public final class StageReport {

    private StageReport() {
    }

    /**
     * @param contract    the Stage form
     * @param result      how the gated run ended
     * @param filesWritten files the agent wrote
     * @param root        the root line of the trace (totals), or null when the run was not traced
     * @param tracePath   where the trace file is, for the reader
     * @param nextStage   the ID of the next Stage in the plan, or null when unknown
     */
    public static String render(StageContract contract, StageResult result, Set<String> filesWritten, TraceEvent root,
            String tracePath, String nextStage) {
        StringBuilder md = new StringBuilder();
        md.append("## Stage report: ").append(contract.id()).append(' ').append(contract.goal()).append("\n\n");

        md.append("**What I did:** ").append(whatIDid(result)).append(" The owner agent was ").append(contract.agent())
                .append(" (").append(contract.model().label()).append("). Files written: ")
                .append(filesWritten.isEmpty() ? "none" : String.join(", ", filesWritten)).append(".\n\n");

        md.append("**How to test it:** `").append(contract.testCommand()).append("`. Expected result: it passes (exit code 0).\n\n");

        md.append("**Test results:** ").append(testResults(result)).append("\n\n");

        md.append("**How it fits:** ").append(contract.interfaceSpec().isBlank() ? "This Stage's goal is: " + contract.goal()
                : "The interface this Stage provides: " + contract.interfaceSpec()).append(" It depends on: ")
                .append(contract.dependsOn().isEmpty() ? "nothing" : String.join(", ", contract.dependsOn())).append(".\n\n");

        md.append("**Problems or deviations:** ").append(problems(result)).append("\n\n");

        md.append("**Cost and time:** ").append(costLine(result, root)).append(" Trace: ").append(tracePath).append(".\n\n");

        md.append("**Next:** ").append(nextStage == null ? "see PLAN.md." : nextStage + ".").append("\n\n");

        md.append(result.outcome().isGreen()
                ? "Waiting for your approval to continue."
                : "Waiting for your decision. This Stage is NOT done.").append('\n');
        return md.toString();
    }

    private static String whatIDid(StageResult result) {
        return switch (result.outcome()) {
            case GREEN -> "The agent wrote the code and its tests, the tests were locked, and the green gate passed"
                    + (result.attemptsUsed() == 0 ? " without any fix attempt." : " after " + result.attemptsUsed() + " fix attempt(s).")
                    + " An independent reviewer then said yes.";
            case STOPPED_REVIEW_REJECTED -> "The gate was green, but the independent reviewer said NO, so the Stage is not done.";
            case STOPPED_ATTEMPTS_USED -> "The gate stayed red and all " + result.attemptsUsed() + " allowed fix attempts were used.";
            case STOPPED_TIME -> "The Stage's time limit ran out.";
            case STOPPED_TEST_LOCK -> "A locked test or build script was changed, so the run was stopped at once.";
            case STOPPED_DISPUTE -> "The agent says a locked test is wrong and asked you to decide.";
            case STOPPED_WRITE_PHASE -> "The write phase did not finish.";
            case STOPPED_MODEL_FAILURE -> "The model failed in a way that trying again cannot fix.";
            case STOPPED_BLOCKED -> "The agent said it is blocked and explained why.";
        };
    }

    private static String testResults(StageResult result) {
        StringBuilder text = new StringBuilder();
        text.append(result.outcome().isGreen() ? "PASS. " : "NOT GREEN (" + result.outcome() + "). ").append(result.message());
        for (AttemptRecord attempt : result.attempts()) {
            text.append("\n- Fix attempt ").append(attempt.number()).append(": ").append(attempt.verdict());
        }
        if (result.review() != null) {
            text.append("\n- Independent review: ").append(result.review().approved() ? "yes" : "NO").append(" - ")
                    .append(result.review().reason());
        }
        return text.toString();
    }

    private static String problems(StageResult result) {
        return switch (result.outcome()) {
            case GREEN -> result.attemptsUsed() == 0 ? "none." : "the gate was red at first; " + result.attemptsUsed()
                    + " fix attempt(s) were needed.";
            case STOPPED_DISPUTE -> "a test dispute is open. Decide with --accept-dispute or --keep-test.";
            default -> result.message();
        };
    }

    private static String costLine(StageResult result, TraceEvent root) {
        String elapsed = String.format(Locale.ROOT, "%.1f s", result.elapsed().toMillis() / 1000.0);
        if (root == null) {
            return "Time " + elapsed + "; no trace was kept.";
        }
        return String.format(Locale.ROOT, "Time %s; %d tokens; $%.4f in total.", elapsed, root.tokens(), root.costUsd());
    }
}
