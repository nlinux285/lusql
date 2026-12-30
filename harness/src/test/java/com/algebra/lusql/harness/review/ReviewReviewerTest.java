package com.algebra.lusql.harness.review;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.harness.agents.FakeModel;
import com.algebra.lusql.harness.contract.ModelTier;
import com.algebra.lusql.harness.contract.StageContract;
import com.algebra.lusql.harness.gate.GateResult;
import com.algebra.lusql.harness.gate.GateSupport;
import com.algebra.lusql.harness.gate.ReviewVerdict;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * P1.S4.T2: the independent reviewer. It sees the goal, the test and the changes and nothing of the
 * writer's own story, it answers yes or no in strict JSON, and it fails closed.
 */
class ReviewReviewerTest {

    @TempDir
    Path root;

    FakeModel model = new FakeModel();
    StageContract contract = GateSupport.contract();
    GateResult green = new GateResult(true, null, "", List.of("compile", "stage test", "all tests", "goal check"));

    @BeforeEach
    void setUp() throws IOException {
        Files.createDirectories(root.resolve("src/main"));
        Files.write(root.resolve("src/main/A.txt"), "THE-CODE-TEXT".getBytes(StandardCharsets.UTF_8));
    }

    private ReviewVerdict review() throws IOException {
        return new Reviewer(model, ModelTier.MID, root).review(contract, Set.of("src/main/A.txt"), green);
    }

    @Test
    void theReviewerSaysYes() throws IOException {
        model.reply("{\"verdict\":\"yes\",\"reason\":\"looks right\"}", 100, 20);
        ReviewVerdict verdict = review();
        assertTrue(verdict.approved());
        assertEquals("looks right", verdict.reason());
        assertEquals(120, verdict.tokens());
        assertEquals(1, model.callCount());
    }

    @Test
    void theReviewerSaysNo() throws IOException {
        model.reply("{\"verdict\":\"no\",\"reason\":\"the test is trivial\"}");
        ReviewVerdict verdict = review();
        assertFalse(verdict.approved());
        assertEquals("the test is trivial", verdict.reason());
    }

    @Test
    void aJsonFenceAroundTheAnswerIsTolerated() throws IOException {
        model.reply("```json\n{\"verdict\":\"yes\",\"reason\":\"fine\"}\n```");
        assertTrue(review().approved());
    }

    @Test
    void unusableAnswersFailClosed() throws IOException {
        for (String bad : new String[] {"yes", "I think it is fine", "{\"verdict\":\"maybe\",\"reason\":\"x\"}",
                "{\"verdict\":\"yes\"}", "{\"verdict\":\"yes\",\"reason\":\"  \"}",
                "{\"verdict\":\"yes\",\"reason\":\"x\",\"extra\":1}", "{\"verdict\":\"YES\",\"reason\":\"x\"}", ""}) {
            FakeModel one = new FakeModel().reply(bad);
            ReviewVerdict verdict = new Reviewer(one, ModelTier.MID, root).review(contract, Set.of("src/main/A.txt"), green);
            assertFalse(verdict.approved(), "must not approve: '" + bad + "'");
            assertTrue(verdict.reason().contains("not approved"), verdict.reason());
        }
    }

    @Test
    void aRetriableFailureIsRetriedThenUsed() throws IOException {
        model.failRetriable("busy").reply("{\"verdict\":\"yes\",\"reason\":\"ok\"}");
        assertTrue(review().approved());
        assertEquals(2, model.callCount());
    }

    @Test
    void keepsFailingMeansNo() throws IOException {
        FakeModel always = new FakeModel().failRetriable("busy 1").failRetriable("busy 2").failRetriable("busy 3");
        ReviewVerdict verdict = new Reviewer(always, ModelTier.MID, root).review(contract, Set.of(), green);
        assertFalse(verdict.approved());
        assertEquals(3, always.callCount(), "one try and two retries, then it gives up");
    }

    @Test
    void aFatalFailureMeansNoWithoutRetrying() throws IOException {
        model.failFatal("not logged in");
        ReviewVerdict verdict = review();
        assertFalse(verdict.approved());
        assertTrue(verdict.reason().contains("not logged in"));
        assertEquals(1, model.callCount());
    }

    @Test
    void thePromptHoldsGoalTestAndChangesAndNothingOfTheWritersStory() throws IOException {
        String prompt = new Reviewer(model, ModelTier.MID, root).prompt(contract, Set.of("src/main/A.txt"), green);
        assertTrue(prompt.contains(contract.goal()));
        assertTrue(prompt.contains(contract.interfaceSpec()));
        assertTrue(prompt.contains(contract.outOfScope()));
        assertTrue(prompt.contains("run with: " + contract.testCommand()));
        assertTrue(prompt.contains("--- src/main/A.txt ---"));
        assertTrue(prompt.contains("THE-CODE-TEXT"));
        assertTrue(prompt.contains("green: all gate steps passed"));
        assertTrue(prompt.contains("\"verdict\""));
        assertFalse(prompt.contains("summary"), "the writer's own summary must not be shown");
        assertFalse(prompt.contains("finished"), "the writer's own words must not be shown");
    }

    @Test
    void theReviewerUsesTheTierItWasGiven() throws IOException {
        model.reply("{\"verdict\":\"yes\",\"reason\":\"ok\"}");
        Reviewer reviewer = new Reviewer(model, ModelTier.STRONG, root);
        reviewer.review(contract, Set.of(), green);
        assertEquals(List.of(ModelTier.STRONG), model.tiers());
        assertEquals("strong", reviewer.modelLabel());
    }

    @Test
    void bigFilesAreCutAndMissingFilesDoNotCrashTheReview() throws IOException {
        Files.write(root.resolve("src/main/Big.txt"), "x".repeat(Reviewer.MAX_FILE_CHARS * 2).getBytes(StandardCharsets.UTF_8));
        String prompt = new Reviewer(model, ModelTier.MID, root).prompt(contract,
                Set.of("src/main/Big.txt", "src/main/Gone.txt"), green);
        assertTrue(prompt.contains("[cut off]"));
        assertTrue(prompt.contains("file not found: src/main/Gone.txt"));
        assertTrue(prompt.length() < Reviewer.MAX_TOTAL_CHARS + 3000);
    }

    @Test
    void noFilesAreSaidPlainly() throws IOException {
        assertTrue(new Reviewer(model, ModelTier.MID, root).prompt(contract, Set.of(), green).contains("(no files were written)"));
    }
}
