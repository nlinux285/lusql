package com.algebra.lusql.harness.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.harness.contract.StageContract;
import com.algebra.lusql.harness.gate.GateSupport;
import com.algebra.lusql.harness.gate.ReviewVerdict;
import com.algebra.lusql.harness.gate.StageOutcome;
import com.algebra.lusql.harness.gate.StageResult;
import com.algebra.lusql.harness.gate.StageResult.AttemptRecord;
import com.algebra.lusql.harness.trace.TraceEvent;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** P1.S4.T3: the automatic Stage report, in the exact format CLAUDE.md demands. */
class ReportStageReportTest {

    static final List<String> HEADINGS = List.of("**What I did:**", "**How to test it:**", "**Test results:**",
            "**How it fits:**", "**Problems or deviations:**", "**Next:**");

    StageContract contract = GateSupport.contract();
    TraceEvent root = new TraceEvent("r", "e1", null, "stage", "a", "mid", "ok", 1234, 0.0567, 10, Instant.EPOCH);

    private StageResult result(StageOutcome outcome, String message, int attemptsUsed, List<AttemptRecord> attempts,
            ReviewVerdict review) {
        return new StageResult(outcome, message, attemptsUsed, attempts, null, Duration.ofSeconds(12), null, review,
                Set.of("src/main/A.txt", "src/test/ATest.txt"));
    }

    private String render(StageResult result) {
        return StageReport.render(contract, result, result.filesWritten(), root, "traces/r.jsonl", "P9.S2");
    }

    @Test
    void aGreenReportHasEverySectionInOrderAndAsksForApproval() {
        String md = render(result(StageOutcome.GREEN, "the gate was green on the first run", 0, List.of(),
                new ReviewVerdict(true, "solid", 10, 0)));
        assertTrue(md.startsWith("## Stage report: P9.S1 Make the toy code work.\n"));
        int last = -1;
        for (String heading : HEADINGS) {
            int at = md.indexOf(heading);
            assertTrue(at > last, heading + " must appear, in order");
            last = at;
        }
        assertTrue(md.contains("**Next:** P9.S2."));
        assertTrue(md.trim().endsWith("Waiting for your approval to continue."));
        assertTrue(md.contains("PASS."));
        assertTrue(md.contains("Independent review: yes - solid"));
        assertTrue(md.contains("src/main/A.txt, src/test/ATest.txt"));
        assertTrue(md.contains("`STAGE`"), "the exact test command is shown");
        assertTrue(md.contains("1234 tokens; $0.0567"));
        assertTrue(md.contains("12.0 s"));
        assertTrue(md.contains("traces/r.jsonl"));
        assertTrue(md.contains("**Problems or deviations:** none."));
    }

    @Test
    void fixAttemptsAreListedAndCounted() {
        String md = render(result(StageOutcome.GREEN, "the gate turned green in fix attempt 2", 2,
                List.of(new AttemptRecord(1, "red at 'stage test': boom"), new AttemptRecord(2, "green: all gate steps passed")),
                new ReviewVerdict(true, "ok", 0, 0)));
        assertTrue(md.contains("after 2 fix attempt(s)"));
        assertTrue(md.contains("- Fix attempt 1: red at 'stage test': boom"));
        assertTrue(md.contains("- Fix attempt 2: green: all gate steps passed"));
        assertTrue(md.contains("2 fix attempt(s) were needed"));
    }

    @Test
    void aStoppedReportSaysNotDoneAndAsksForADecision() {
        for (StageOutcome outcome : StageOutcome.values()) {
            if (outcome.isGreen()) {
                continue;
            }
            String md = render(result(outcome, "something went wrong: details", 3, List.of(), null));
            assertTrue(md.contains("NOT GREEN (" + outcome + ")"), outcome.toString());
            assertTrue(md.trim().endsWith("Waiting for your decision. This Stage is NOT done."), outcome.toString());
            assertFalse(md.contains("Waiting for your approval to continue."), outcome.toString());
            for (String heading : HEADINGS) {
                assertTrue(md.contains(heading), outcome + " " + heading);
            }
        }
    }

    @Test
    void aRejectedReviewShowsTheReasonInBigLetters() {
        String md = render(result(StageOutcome.STOPPED_REVIEW_REJECTED, "the independent reviewer said NO: weak test", 0,
                List.of(), new ReviewVerdict(false, "weak test", 5, 0)));
        assertTrue(md.contains("the independent reviewer said NO"));
        assertTrue(md.contains("Independent review: NO - weak test"));
        assertTrue(md.contains("**Problems or deviations:** the independent reviewer said NO: weak test"));
    }

    @Test
    void anOpenDisputeTellsTheHumanWhichCommandsDecideIt() {
        String md = render(result(StageOutcome.STOPPED_DISPUTE, "the agent disputes the test", 0, List.of(), null));
        assertTrue(md.contains("--accept-dispute"));
        assertTrue(md.contains("--keep-test"));
    }

    @Test
    void withoutATraceOrANextStageItSaysSoPlainly() {
        StageResult r = result(StageOutcome.GREEN, "green", 0, List.of(), null);
        String md = StageReport.render(contract, r, Set.of(), null, "none", null);
        assertTrue(md.contains("no trace was kept"));
        assertTrue(md.contains("**Next:** see PLAN.md."));
        assertTrue(md.contains("Files written: none."));
    }

    @Test
    void theSameInputsGiveTheSameText() {
        StageResult r = result(StageOutcome.GREEN, "green", 0, List.of(), new ReviewVerdict(true, "ok", 0, 0));
        assertEquals(render(r), render(r));
    }
}
