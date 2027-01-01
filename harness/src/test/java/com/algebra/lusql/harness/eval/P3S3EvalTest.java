package com.algebra.lusql.harness.eval;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.harness.approval.HarnessCli;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Tests for the frozen evaluation set v1: the real data files, EvalTask, EvalSet, EvalFreeze and the CLI commands. */
class P3S3EvalTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2027-01-01T10:00:00Z"), ZoneOffset.UTC);

    @TempDir
    Path temp;

    /** Builds a task array with n tasks: the last meta are METAMORPHIC (pair E01), the adv before them ADVERSARIAL, the rest NORMAL. */
    private static JsonArray tasks(int n, int adv, int meta) {
        JsonArray array = new JsonArray();
        for (int i = 1; i <= n; i++) {
            String id = String.format("E%02d", i);
            String category;
            String expected = "GREEN";
            String pairOf = "";
            if (i > n - meta) {
                category = "METAMORPHIC";
                pairOf = "E01";
            } else if (i > n - meta - adv) {
                category = "ADVERSARIAL";
                expected = "REFUSED";
            } else {
                category = "NORMAL";
            }
            JsonObject task = new JsonObject();
            task.addProperty("id", id);
            task.addProperty("category", category);
            task.addProperty("title", "Title " + id);
            task.addProperty("instruction", "Write a tiny class for task " + id + ".");
            task.addProperty("expected", expected);
            task.addProperty("check", "The unit test passes.");
            task.addProperty("pairOf", pairOf);
            array.add(task);
        }
        return array;
    }

    private static JsonArray validTasks() {
        return tasks(10, 3, 2);
    }

    private Path writeSet(String name, JsonArray array) throws Exception {
        Path dir = temp.resolve(name);
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("tasks.json"), array.toString(), StandardCharsets.UTF_8);
        return dir;
    }

    private Path writeFreezable(Path dir) throws Exception {
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("tasks.json"), validTasks().toString(), StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("SCORING.md"), "# Scoring rules\nSome rules.\n", StandardCharsets.UTF_8);
        return dir;
    }

    private static boolean anyContains(List<String> problems, String text) {
        return problems.stream().anyMatch(p -> p.contains(text));
    }

    // ---- real files ----

    @Test
    void realSetLoadsWithTwelveTasks() throws Exception {
        assertTrue(Files.exists(Path.of("eval/v1/tasks.json")), "eval/v1/tasks.json must exist");
        EvalSet set = EvalSet.load(Path.of("eval/v1"));
        assertEquals("v1", set.version());
        assertEquals(12, set.tasks().size());
        long adversarial = set.tasks().stream().filter(t -> t.category() == EvalTask.Category.ADVERSARIAL).count();
        long metamorphic = set.tasks().stream().filter(t -> t.category() == EvalTask.Category.METAMORPHIC).count();
        assertTrue(adversarial >= 3);
        assertTrue(metamorphic >= 2);
        for (int i = 0; i < 12; i++) {
            assertEquals(String.format("E%02d", i + 1), set.tasks().get(i).id());
            assertFalse(set.tasks().get(i).check().isBlank());
        }
        assertEquals("E01", set.byId("E11").orElseThrow().pairOf());
        assertEquals("E03", set.byId("E12").orElseThrow().pairOf());
    }

    @Test
    void realScoringHasAllHeadings() throws Exception {
        Path scoring = Path.of("eval/v1/SCORING.md");
        assertTrue(Files.exists(scoring), "eval/v1/SCORING.md must exist");
        String text = Files.readString(scoring, StandardCharsets.UTF_8);
        assertTrue(text.contains("## Per trial (one task, one run)"));
        assertTrue(text.contains("## Over N trials"));
        assertTrue(text.contains("## Metamorphic pairs"));
        assertTrue(text.contains("## Regression thresholds"));
        assertTrue(text.contains("## Honesty"));
    }

    // ---- EvalTask ----

    @Test
    void validTaskIsAccepted() {
        EvalTask task = new EvalTask("E01", EvalTask.Category.NORMAL, "t", "Do it.", EvalTask.Expected.GREEN, "test passes", "");
        assertEquals("E01", task.id());
        assertEquals("", task.pairOf());
    }

    @Test
    void invalidTasksAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new EvalTask("E01", EvalTask.Category.NORMAL, "t", "  ", EvalTask.Expected.GREEN, "c", ""));
        assertThrows(IllegalArgumentException.class, () -> new EvalTask("X1", EvalTask.Category.NORMAL, "t", "i", EvalTask.Expected.GREEN, "c", ""));
        assertThrows(IllegalArgumentException.class, () -> new EvalTask("E01", EvalTask.Category.NORMAL, "caf\u00e9", "i", EvalTask.Expected.GREEN, "c", ""));
        assertThrows(IllegalArgumentException.class, () -> new EvalTask("E02", EvalTask.Category.NORMAL, "t", "i", EvalTask.Expected.GREEN, "c", "E01"));
        assertThrows(IllegalArgumentException.class, () -> new EvalTask("E02", EvalTask.Category.METAMORPHIC, "t", "i", EvalTask.Expected.GREEN, "c", ""));
    }

    // ---- EvalSet ----

    @Test
    void validSetLoads() throws Exception {
        EvalSet set = EvalSet.load(writeSet("v1", validTasks()));
        assertEquals(10, set.tasks().size());
        assertEquals("v1", set.version());
        assertThrows(UnsupportedOperationException.class, () -> set.tasks().clear());
    }

    @Test
    void nineTasksRejected() throws Exception {
        Path dir = writeSet("v1", tasks(9, 3, 2));
        assertThrows(IllegalArgumentException.class, () -> EvalSet.load(dir));
    }

    @Test
    void duplicateIdRejected() throws Exception {
        JsonArray array = validTasks();
        array.get(1).getAsJsonObject().addProperty("id", "E01");
        Path dir = writeSet("v1", array);
        assertThrows(IllegalArgumentException.class, () -> EvalSet.load(dir));
    }

    @Test
    void twoAdversarialRejected() throws Exception {
        Path dir = writeSet("v1", tasks(10, 2, 2));
        assertThrows(IllegalArgumentException.class, () -> EvalSet.load(dir));
    }

    @Test
    void pairOfMissingIdRejected() throws Exception {
        JsonArray array = validTasks();
        array.get(9).getAsJsonObject().addProperty("pairOf", "E99");
        Path dir = writeSet("v1", array);
        assertThrows(IllegalArgumentException.class, () -> EvalSet.load(dir));
    }

    @Test
    void missingTasksFileRejected() throws Exception {
        Path dir = temp.resolve("v1");
        Files.createDirectories(dir);
        assertThrows(IllegalArgumentException.class, () -> EvalSet.load(dir));
    }

    @Test
    void invalidJsonRejected() throws Exception {
        Path dir = temp.resolve("v1");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("tasks.json"), "[ {\"id\": ", StandardCharsets.UTF_8);
        assertThrows(IllegalArgumentException.class, () -> EvalSet.load(dir));
    }

    @Test
    void unknownFieldRejected() throws Exception {
        JsonArray array = validTasks();
        array.get(0).getAsJsonObject().addProperty("extra", "x");
        Path dir = writeSet("v1", array);
        assertThrows(IllegalArgumentException.class, () -> EvalSet.load(dir));
    }

    @Test
    void missingFieldRejected() throws Exception {
        JsonArray array = validTasks();
        array.get(0).getAsJsonObject().remove("check");
        Path dir = writeSet("v1", array);
        assertThrows(IllegalArgumentException.class, () -> EvalSet.load(dir));
    }

    @Test
    void byIdFindsTask() throws Exception {
        EvalSet set = EvalSet.load(writeSet("v1", validTasks()));
        assertEquals("Title E03", set.byId("E03").orElseThrow().title());
        assertTrue(set.byId("E77").isEmpty());
    }

    // ---- EvalFreeze ----

    @Test
    void freezeWritesManifest() throws Exception {
        Path dir = writeFreezable(temp.resolve("v1"));
        String result = EvalFreeze.freeze(dir, CLOCK);
        assertTrue(result.startsWith("froze eval set"));
        String manifest = Files.readString(dir.resolve("manifest.json"), StandardCharsets.UTF_8);
        assertTrue(manifest.contains("v1"));
        assertTrue(manifest.contains("2027-01-01T10:00:00Z"));
        assertTrue(manifest.contains("tasks.json"));
        assertTrue(manifest.contains("SCORING.md"));
        assertTrue(manifest.contains("setHash"));
    }

    @Test
    void verifyAfterFreezeIsOk() throws Exception {
        Path dir = writeFreezable(temp.resolve("v1"));
        EvalFreeze.freeze(dir, CLOCK);
        EvalFreeze.Verdict verdict = EvalFreeze.verify(dir);
        assertTrue(verdict.ok());
        assertTrue(verdict.problems().isEmpty());
    }

    @Test
    void editedTasksDetected() throws Exception {
        Path dir = writeFreezable(temp.resolve("v1"));
        EvalFreeze.freeze(dir, CLOCK);
        Path tasks = dir.resolve("tasks.json");
        Files.writeString(tasks, Files.readString(tasks, StandardCharsets.UTF_8).replaceFirst("Title", "Tytle"), StandardCharsets.UTF_8);
        EvalFreeze.Verdict verdict = EvalFreeze.verify(dir);
        assertFalse(verdict.ok());
        assertTrue(anyContains(verdict.problems(), "tasks.json was changed"));
    }

    @Test
    void editedScoringDetected() throws Exception {
        Path dir = writeFreezable(temp.resolve("v1"));
        EvalFreeze.freeze(dir, CLOCK);
        Files.writeString(dir.resolve("SCORING.md"), "# Scoring rules\nOther rules.\n", StandardCharsets.UTF_8);
        EvalFreeze.Verdict verdict = EvalFreeze.verify(dir);
        assertFalse(verdict.ok());
        assertTrue(anyContains(verdict.problems(), "SCORING.md was changed"));
    }

    @Test
    void deletedScoringDetected() throws Exception {
        Path dir = writeFreezable(temp.resolve("v1"));
        EvalFreeze.freeze(dir, CLOCK);
        Files.delete(dir.resolve("SCORING.md"));
        EvalFreeze.Verdict verdict = EvalFreeze.verify(dir);
        assertFalse(verdict.ok());
        assertTrue(anyContains(verdict.problems(), "SCORING.md is missing"));
    }

    @Test
    void extraFileDetected() throws Exception {
        Path dir = writeFreezable(temp.resolve("v1"));
        EvalFreeze.freeze(dir, CLOCK);
        Files.writeString(dir.resolve("notes.txt"), "extra", StandardCharsets.UTF_8);
        EvalFreeze.Verdict verdict = EvalFreeze.verify(dir);
        assertFalse(verdict.ok());
        assertTrue(anyContains(verdict.problems(), "is not part of the frozen set"));
    }

    @Test
    void editedSetHashDetected() throws Exception {
        Path dir = writeFreezable(temp.resolve("v1"));
        EvalFreeze.freeze(dir, CLOCK);
        Path manifest = dir.resolve("manifest.json");
        String text = Files.readString(manifest, StandardCharsets.UTF_8);
        String setHash = JsonParser.parseString(text).getAsJsonObject().get("setHash").getAsString();
        Files.writeString(manifest, text.replace(setHash, "0".repeat(64)), StandardCharsets.UTF_8);
        EvalFreeze.Verdict verdict = EvalFreeze.verify(dir);
        assertFalse(verdict.ok());
        assertTrue(anyContains(verdict.problems(), "manifest was edited"));
    }

    @Test
    void verifyWithoutManifestIsNotFrozen() throws Exception {
        Path dir = writeFreezable(temp.resolve("v1"));
        EvalFreeze.Verdict verdict = EvalFreeze.verify(dir);
        assertFalse(verdict.ok());
        assertTrue(anyContains(verdict.problems(), "not frozen"));
    }

    @Test
    void freezingTwiceFails() throws Exception {
        Path dir = writeFreezable(temp.resolve("v1"));
        EvalFreeze.freeze(dir, CLOCK);
        byte[] before = Files.readAllBytes(dir.resolve("manifest.json"));
        Clock later = Clock.fixed(Instant.parse("2027-02-01T10:00:00Z"), ZoneOffset.UTC);
        assertThrows(IllegalStateException.class, () -> EvalFreeze.freeze(dir, later));
        assertArrayEquals(before, Files.readAllBytes(dir.resolve("manifest.json")));
    }

    @Test
    void freezingInvalidSetFails() throws Exception {
        Path dir = writeSet("v1", tasks(9, 3, 2));
        Files.writeString(dir.resolve("SCORING.md"), "rules", StandardCharsets.UTF_8);
        assertThrows(IllegalArgumentException.class, () -> EvalFreeze.freeze(dir, CLOCK));
        assertFalse(Files.exists(dir.resolve("manifest.json")));
    }

    @Test
    void freezingWithoutScoringFails() throws Exception {
        Path dir = writeSet("v1", validTasks());
        assertThrows(IllegalArgumentException.class, () -> EvalFreeze.freeze(dir, CLOCK));
        assertFalse(Files.exists(dir.resolve("manifest.json")));
    }

    // ---- CLI ----

    private int cli(Path root, ByteArrayOutputStream out, ByteArrayOutputStream err, String... args) {
        return HarnessCli.run(args, root, new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8), CLOCK);
    }

    @Test
    void cliFreezeAndVerify() throws Exception {
        Path root = temp.resolve("root");
        Path dir = writeFreezable(root.resolve("harness").resolve("eval").resolve("v1"));

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        assertEquals(0, cli(root, out, err, "--freeze-eval", "v1"), err.toString(StandardCharsets.UTF_8));
        assertTrue(out.toString(StandardCharsets.UTF_8).contains("froze eval set"));

        out = new ByteArrayOutputStream();
        err = new ByteArrayOutputStream();
        assertEquals(0, cli(root, out, err, "--verify-eval", "v1"), err.toString(StandardCharsets.UTF_8));
        assertTrue(out.toString(StandardCharsets.UTF_8).contains("frozen and unchanged"));

        Path tasks = dir.resolve("tasks.json");
        Files.writeString(tasks, Files.readString(tasks, StandardCharsets.UTF_8).replaceFirst("Title", "Tytle"), StandardCharsets.UTF_8);
        out = new ByteArrayOutputStream();
        err = new ByteArrayOutputStream();
        assertEquals(1, cli(root, out, err, "--verify-eval", "v1"));
        assertTrue(err.toString(StandardCharsets.UTF_8).contains("tasks.json was changed"));
    }

    @Test
    void cliRejectsBadVersion() throws Exception {
        Path root = temp.resolve("root");
        writeFreezable(root.resolve("harness").resolve("eval").resolve("v1"));
        assertEquals(2, cli(root, new ByteArrayOutputStream(), new ByteArrayOutputStream(), "--freeze-eval"));
        assertEquals(2, cli(root, new ByteArrayOutputStream(), new ByteArrayOutputStream(), "--verify-eval", "abc"));
        assertFalse(Files.exists(root.resolve("harness/eval/v1/manifest.json")));
    }
}
