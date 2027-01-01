package com.algebra.lusql.harness.agents;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.algebra.lusql.harness.contract.ModelTier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Tests for the written routing policy and the routing model adapter. */
class P3S1RoutingTest {

    /** A fake model that records every tier it is asked and fails for the tiers in a set. */
    private static final class Recorder implements ModelAdapter {
        final List<ModelTier> calls = new ArrayList<>();
        final Set<ModelTier> failing;
        final boolean fatal;

        Recorder(Set<ModelTier> failing, boolean fatal) {
            this.failing = failing;
            this.fatal = fatal;
        }

        @Override
        public ModelReply ask(ModelTier tier, String prompt) throws ModelFailureException {
            calls.add(tier);
            if (failing.contains(tier)) {
                String message = tier.label() + " down";
                throw fatal ? ModelFailureException.fatal(message) : ModelFailureException.retriable(message);
            }
            return new ModelReply("from " + tier.label(), 1, 1, 0.0);
        }
    }

    /** Turns single quotes into double quotes so inline JSON stays readable. */
    private static String json(String text) {
        return text.replace('\'', '"');
    }

    /** Loads the real routing file and fails the test if it does not exist. */
    private static RoutingPolicy policy() throws Exception {
        Path file = Path.of("routing.json");
        assertTrue(Files.exists(file), "routing.json not found in " + Path.of("").toAbsolutePath());
        return RoutingPolicy.load(file);
    }

    private static RoutingModel model(Recorder recorder) throws Exception {
        return new RoutingModel(recorder, policy());
    }

    private static Set<ModelTier> tiers(ModelTier... tiers) {
        Set<ModelTier> set = EnumSet.noneOf(ModelTier.class);
        set.addAll(List.of(tiers));
        return set;
    }

    @Test
    void realFileLoadsAndAnswers() throws Exception {
        RoutingPolicy policy = policy();
        assertEquals(ModelTier.STRONG, policy.tierFor("writer", RoutingPolicy.Difficulty.HARD));
        assertEquals(ModelTier.LIGHT, policy.tierFor("reviewer", RoutingPolicy.Difficulty.EASY));
        assertEquals(ModelTier.LIGHT, policy.tierFor("docs", RoutingPolicy.Difficulty.NORMAL));
        assertEquals(Optional.of(ModelTier.MID), policy.escalate(ModelTier.LIGHT));
        assertEquals(Optional.of(ModelTier.STRONG), policy.escalate(ModelTier.MID));
        assertTrue(policy.escalate(ModelTier.STRONG).isEmpty());
        assertEquals(List.of(ModelTier.MID, ModelTier.LIGHT), policy.fallbacks(ModelTier.STRONG));
        assertTrue(policy.roles().containsAll(Set.of("writer", "reviewer", "docs")));
    }

    @Test
    void difficultyParse() {
        assertEquals(RoutingPolicy.Difficulty.HARD, RoutingPolicy.Difficulty.parse("Hard"));
        assertThrows(IllegalArgumentException.class, () -> RoutingPolicy.Difficulty.parse("huge"));
    }

    @Test
    void unknownRoleThrows() throws Exception {
        RoutingPolicy policy = policy();
        assertThrows(IllegalArgumentException.class,
                () -> policy.tierFor("nobody", RoutingPolicy.Difficulty.EASY));
    }

    @Test
    void badJsonThrows() {
        assertThrows(IllegalArgumentException.class, () -> RoutingPolicy.fromJson("{not json"));
    }

    @Test
    void missingDifficultyThrows() {
        String text = json("{'roles':{'w':{'easy':'mid','normal':'mid'}},'escalation':{},'fallback':{}}");
        assertThrows(IllegalArgumentException.class, () -> RoutingPolicy.fromJson(text));
    }

    @Test
    void unknownTierThrows() {
        String text = json("{'roles':{'w':{'easy':'mid','normal':'mid','hard':'giant'}},'escalation':{},'fallback':{}}");
        assertThrows(IllegalArgumentException.class, () -> RoutingPolicy.fromJson(text));
    }

    @Test
    void fallbackContainingOwnTierThrows() {
        String text = json("{'roles':{'w':{'easy':'mid','normal':'mid','hard':'mid'}},'escalation':{},'fallback':{'mid':['mid']}}");
        assertThrows(IllegalArgumentException.class, () -> RoutingPolicy.fromJson(text));
    }

    @Test
    void successOnRequestedTier() throws Exception {
        Recorder recorder = new Recorder(tiers(), false);
        RoutingModel model = model(recorder);
        ModelReply reply = model.ask(ModelTier.MID, "hi");
        assertEquals("from mid", reply.text());
        assertEquals(List.of(ModelTier.MID), recorder.calls);
        assertTrue(model.notes().isEmpty());
        assertEquals(ModelTier.MID, model.usedTier());
    }

    @Test
    void strongFailsFallsBackToMid() throws Exception {
        Recorder recorder = new Recorder(tiers(ModelTier.STRONG), false);
        RoutingModel model = model(recorder);
        ModelReply reply = model.ask(ModelTier.STRONG, "hi");
        assertEquals("from mid", reply.text());
        assertEquals(ModelTier.MID, model.usedTier());
        assertEquals(1, model.notes().size());
        assertTrue(model.notes().get(0).contains("strong"));
        assertTrue(model.notes().get(0).contains("mid"));
    }

    @Test
    void strongAndMidFailFallsBackToLight() throws Exception {
        Recorder recorder = new Recorder(tiers(ModelTier.STRONG, ModelTier.MID), true);
        RoutingModel model = model(recorder);
        ModelReply reply = model.ask(ModelTier.STRONG, "hi");
        assertEquals("from light", reply.text());
        assertEquals(ModelTier.LIGHT, model.usedTier());
        assertEquals(2, model.notes().size());
        assertEquals(List.of(ModelTier.STRONG, ModelTier.MID, ModelTier.LIGHT), recorder.calls);
    }

    @Test
    void allFailThrowsLastException() throws Exception {
        Recorder recorder = new Recorder(tiers(ModelTier.STRONG, ModelTier.MID, ModelTier.LIGHT), false);
        RoutingModel model = model(recorder);
        try {
            model.ask(ModelTier.STRONG, "hi");
            fail("expected a ModelFailureException");
        } catch (ModelFailureException e) {
            assertEquals("light down", e.getMessage());
        }
        assertEquals(2, model.notes().size());
    }

    @Test
    void noFallbacksRethrowsOriginal() throws Exception {
        RoutingPolicy policy = RoutingPolicy.fromJson(
                json("{'roles':{'w':{'easy':'mid','normal':'mid','hard':'mid'}},'escalation':{},'fallback':{}}"));
        Recorder recorder = new Recorder(tiers(ModelTier.MID), false);
        RoutingModel model = new RoutingModel(recorder, policy);
        try {
            model.ask(ModelTier.MID, "hi");
            fail("expected a ModelFailureException");
        } catch (ModelFailureException e) {
            assertEquals("mid down", e.getMessage());
        }
        assertEquals(List.of(ModelTier.MID), recorder.calls);
        assertTrue(model.notes().isEmpty());
    }

    @Test
    void escalateLightAsksMid() throws Exception {
        Recorder recorder = new Recorder(tiers(), false);
        RoutingModel model = model(recorder);
        ModelReply reply = model.askAfterFailedAttempt(ModelTier.LIGHT, "hi");
        assertEquals("from mid", reply.text());
        assertEquals(List.of(ModelTier.MID), recorder.calls);
        assertTrue(model.notes().stream().anyMatch(n -> n.contains("escalating")));
    }

    @Test
    void escalateMidAsksStrongOnce() throws Exception {
        Recorder recorder = new Recorder(tiers(), false);
        RoutingModel model = model(recorder);
        model.askAfterFailedAttempt(ModelTier.MID, "hi");
        assertEquals(List.of(ModelTier.STRONG), recorder.calls);
        assertEquals(ModelTier.STRONG, model.usedTier());
    }

    @Test
    void escalateStrongTriesStrongAgain() throws Exception {
        Recorder recorder = new Recorder(tiers(), false);
        RoutingModel model = model(recorder);
        model.askAfterFailedAttempt(ModelTier.STRONG, "hi");
        assertEquals(List.of(ModelTier.STRONG), recorder.calls);
        assertTrue(model.notes().stream().anyMatch(n -> n.contains("no stronger tier")));
    }

    @Test
    void escalationWithUnavailableStrongerTierFallsBack() throws Exception {
        Recorder recorder = new Recorder(tiers(ModelTier.MID), false);
        RoutingModel model = model(recorder);
        ModelReply reply = model.askAfterFailedAttempt(ModelTier.LIGHT, "hi");
        assertEquals("from light", reply.text());
        assertEquals(List.of(ModelTier.MID, ModelTier.LIGHT), recorder.calls);
        assertEquals(ModelTier.LIGHT, model.usedTier());
        assertEquals(2, model.notes().size());
        assertTrue(model.notes().get(0).contains("escalating"));
        assertTrue(model.notes().get(1).contains("falling back"));
    }

    @Test
    void notesReturnsCopy() throws Exception {
        Recorder recorder = new Recorder(tiers(ModelTier.STRONG), false);
        RoutingModel model = model(recorder);
        model.ask(ModelTier.STRONG, "hi");
        List<String> notes = model.notes();
        try {
            notes.clear();
        } catch (UnsupportedOperationException expected) {
            // an unmodifiable copy is fine too
        }
        assertEquals(1, model.notes().size());
    }

    @Test
    void usedTierIsNullBeforeSuccess() throws Exception {
        RoutingModel model = model(new Recorder(tiers(), false));
        assertEquals(null, model.usedTier());
    }

    @Test
    void nullConstructorArgumentsRejected() throws Exception {
        RoutingPolicy policy = policy();
        Recorder recorder = new Recorder(tiers(), false);
        assertThrowsNullOrIllegal(() -> new RoutingModel(null, policy));
        assertThrowsNullOrIllegal(() -> new RoutingModel(recorder, null));
    }

    private static void assertThrowsNullOrIllegal(Runnable action) {
        try {
            action.run();
            fail("expected NullPointerException or IllegalArgumentException");
        } catch (NullPointerException | IllegalArgumentException expected) {
            // expected
        }
    }
}
