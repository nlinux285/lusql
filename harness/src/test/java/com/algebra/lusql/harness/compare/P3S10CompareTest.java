package com.algebra.lusql.harness.compare;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.harness.agents.FakeModel;
import com.algebra.lusql.harness.agents.ModelAdapter;
import com.algebra.lusql.harness.approval.HarnessCli;
import com.algebra.lusql.harness.contract.ModelTier;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Tests for the routing comparison of Stage P3.S10; no real model, no network, no money. */
class P3S10CompareTest {

    @TempDir
    Path root;

    private final ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
    private final ByteArrayOutputStream errBytes = new ByteArrayOutputStream();
    private final PrintStream out = new PrintStream(outBytes, true, StandardCharsets.UTF_8);
    private final PrintStream err = new PrintStream(errBytes, true, StandardCharsets.UTF_8);
    private final Clock clock = Clock.systemUTC();

    private String outText() {
        return outBytes.toString(StandardCharsets.UTF_8);
    }

    private String errText() {
        return errBytes.toString(StandardCharsets.UTF_8);
    }

    /** Adds the right answer for every call in call order, skipping the first given number of calls. */
    private static void addRight(FakeModel fake, int skip) {
        int index = 0;
        for (int tier = 0; tier < 3; tier++) {
            for (CompareTask task : CompareTask.standard()) {
                if (index >= skip) {
                    fake.reply(task.expected(), 10, 5);
                }
                index++;
            }
        }
    }

    /** A fake model that answers all 15 calls correctly. */
    private static FakeModel allRight() {
        FakeModel fake = new FakeModel();
        addRight(fake, 0);
        return fake;
    }

    /** A fake model whose first answer is the given text and the other 14 are right. */
    private static FakeModel firstAnswer(String text) {
        FakeModel fake = new FakeModel();
        fake.reply(text, 10, 5);
        addRight(fake, 1);
        return fake;
    }

    private List<RoutingCompare.Row> runWith(ModelAdapter model) {
        return RoutingCompare.run(model, CompareTask.standard(), RoutingCompare.tierOrder(), clock);
    }

    @Test
    void isCorrectUsesAnExactCheck() {
        CompareTask number = CompareTask.standard().get(0);
        CompareTask city = CompareTask.standard().get(3);
        assertTrue(number.isCorrect("391"));
        assertTrue(number.isCorrect(" 391. "));
        assertTrue(city.isCorrect("zagreb"));
        assertTrue(number.isCorrect("\"391\""));
        assertFalse(number.isCorrect("392"));
        assertFalse(number.isCorrect("The answer is 391"));
        assertFalse(number.isCorrect(null));
        assertFalse(number.isCorrect(""));
    }

    @Test
    void standardHasFiveDistinctTasks() {
        List<CompareTask> tasks = CompareTask.standard();
        assertEquals(5, tasks.size());
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < tasks.size(); i++) {
            CompareTask task = tasks.get(i);
            assertEquals("t" + (i + 1), task.id());
            ids.add(task.id());
            assertFalse(task.prompt().isBlank());
            assertFalse(task.expected().isBlank());
        }
        assertEquals(5, ids.size());
    }

    @Test
    void allRightAnswersGiveFifteenCorrectRows() {
        FakeModel fake = allRight();
        List<RoutingCompare.Row> rows = runWith(fake);
        assertEquals(15, rows.size());
        for (RoutingCompare.Row row : rows) {
            assertTrue(row.correct());
            assertNull(row.error());
            assertEquals(10, row.inputTokens());
            assertEquals(5, row.outputTokens());
        }
        List<ModelTier> expected = new ArrayList<>();
        for (ModelTier tier : List.of(ModelTier.LIGHT, ModelTier.MID, ModelTier.STRONG)) {
            for (int i = 0; i < 5; i++) {
                expected.add(tier);
            }
        }
        assertEquals(expected, new ArrayList<>(fake.tiers()));
        for (int i = 0; i < 5; i++) {
            assertEquals("t" + (i + 1), rows.get(i).taskId());
        }
    }

    @Test
    void wrongAnswerIsMarkedNotCorrect() {
        List<RoutingCompare.Row> rows = runWith(firstAnswer("banana"));
        assertEquals(15, rows.size());
        assertFalse(rows.get(0).correct());
        assertNull(rows.get(0).error());
        for (int i = 1; i < 15; i++) {
            assertTrue(rows.get(i).correct());
        }
    }

    @Test
    void failureIsRecordedAndComparisonContinues() {
        FakeModel fake = new FakeModel();
        fake.failFatal("not logged in");
        addRight(fake, 1);
        List<RoutingCompare.Row> rows = runWith(fake);
        assertEquals(15, rows.size());
        RoutingCompare.Row first = rows.get(0);
        assertFalse(first.correct());
        assertEquals(0, first.inputTokens());
        assertEquals(0, first.outputTokens());
        assertTrue(first.error() != null && first.error().contains("not logged in"));
        for (int i = 1; i < 15; i++) {
            assertTrue(rows.get(i).correct());
        }
        assertEquals(15, fake.callCount());
    }

    @Test
    void reportShowsBothTables() {
        String md = RoutingCompareReport.markdown(runWith(firstAnswer("banana")));
        assertTrue(md.contains("claude-haiku-5-5"));
        assertTrue(md.contains("claude-sonnet-5-5"));
        assertTrue(md.contains("claude-opus-5-5"));
        assertTrue(md.contains("4/5"));
        assertTrue(md.contains("5/5"));
        assertTrue(md.contains("| Tier | Model | Correct | Tokens | Cost (USD) | Avg seconds |"));
        assertTrue(md.contains("## Every answer"));
        assertTrue(md.contains("| t1 | light | no |"));
    }

    @Test
    void demoCommandPrintsTableAndWritesNoFile() {
        int code = RoutingCompareCommand.run(new String[] {"--routing-compare"}, root, out, err, clock);
        assertEquals(0, code);
        String text = outText();
        assertTrue(text.contains("not real results"));
        assertTrue(text.contains("claude-sonnet-5-5"));
        assertTrue(text.contains("4/5"));
        assertTrue(text.contains("5/5"));
        assertFalse(Files.exists(root.resolve("docs").resolve("routing.md")));
    }

    @Test
    void badArgumentReturnsTwo() {
        int code = RoutingCompareCommand.run(new String[] {"--routing-compare", "--bogus"}, root, out, err, clock);
        assertEquals(2, code);
        assertTrue(errText().contains("error:"));
    }

    @Test
    void realRunWithInjectedModelWritesFile() throws Exception {
        int code = RoutingCompareCommand.run(new String[] {"--routing-compare", "--real"}, root, out, err, clock,
                () -> allRight());
        assertEquals(0, code);
        Path file = root.resolve("docs").resolve("routing.md");
        assertTrue(Files.exists(file));
        String content = Files.readString(file, StandardCharsets.UTF_8);
        assertTrue(content.contains("# Routing comparison on real models"));
        assertTrue(content.contains("5/5"));
        assertTrue(outText().contains("Written to docs/routing.md"));
    }

    @Test
    void realRunWhereNothingAnswersWritesNoFile() {
        Supplier<ModelAdapter> failing = () -> {
            FakeModel fake = new FakeModel();
            for (int i = 0; i < 15; i++) {
                fake.failFatal("not logged in");
            }
            return fake;
        };
        int code = RoutingCompareCommand.run(new String[] {"--routing-compare", "--real"}, root, out, err, clock,
                failing);
        assertEquals(1, code);
        assertTrue(errText().contains("no model answered"));
        assertFalse(Files.exists(root.resolve("docs").resolve("routing.md")));
    }

    @Test
    void realRunWhenSupplierFailsReturnsOne() {
        Supplier<ModelAdapter> broken = () -> {
            throw new IllegalStateException("no claude");
        };
        int code = RoutingCompareCommand.run(new String[] {"--routing-compare", "--real"}, root, out, err, clock,
                broken);
        assertEquals(1, code);
        assertTrue(errText().contains("no claude"));
    }

    @Test
    void harnessCommandLineKnowsRoutingCompare() {
        int code = HarnessCli.run(new String[] {"--routing-compare"}, root, out, err, clock);
        assertEquals(0, code);
        assertTrue(outText().contains("not real results"));
        int usage = HarnessCli.run(new String[0], root, out, err, clock);
        assertEquals(2, usage);
        assertTrue(errText().contains("--routing-compare"));
    }
}
