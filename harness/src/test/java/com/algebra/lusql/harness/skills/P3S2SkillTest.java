package com.algebra.lusql.harness.skills;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.harness.approval.HarnessCli;
import com.algebra.lusql.harness.gate.GateCommands;
import com.algebra.lusql.harness.log.LogWriter;
import com.algebra.lusql.harness.orchestrator.HarnessServices;
import com.algebra.lusql.harness.plan.PlanFile;
import com.algebra.lusql.harness.plan.Status;
import com.algebra.lusql.harness.runtime.TestRunner;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Tests for the reusable stage-gate skill, its files and its command line entry. */
class P3S2SkillTest {

    private static final String OLD_LINE = "old line of text";

    @TempDir
    Path root;

    private final List<String> ran = new ArrayList<>();
    private final Map<String, TestRunner.TestResult> results = new HashMap<>();
    private final Clock clock = Clock.fixed(Instant.parse("2027-01-01T10:00:00Z"), ZoneOffset.UTC);
    private final TestRunner runner = (command, timeout) -> {
        ran.add(command);
        return results.getOrDefault(command, new TestRunner.TestResult(0, "ok", false));
    };
    private final HarnessCli.ServicesFactory factory = dir -> new HarnessServices(null, null, null, runner,
            new GateCommands("compile-cmd", "all-tests-cmd"), clock, () -> "run-1");

    @BeforeEach
    void setUp() throws IOException {
        writeContract("P9.S1");
        Files.writeString(root.resolve("PLAN.md"), "# Plan\n\n"
                + "| ID | Task | Resources | Status |\n"
                + "|----|------|-----------|--------|\n"
                + "| P9.S1.T1 | one | x | todo |\n"
                + "| P9.S1.T2 | two | x | in progress |\n", UTF_8);
        Files.writeString(root.resolve("LOG.md"), OLD_LINE + "\n", UTF_8);
    }

    private void writeContract(String id) throws IOException {
        Files.createDirectories(root.resolve("contracts"));
        String json = ("{'id':'" + id + "','goal':'g','agent':'a','model':'mid','allowedFiles':['src/x.txt'],"
                + "'interface':'i','dependsOn':[],'testCommand':'stage-test-cmd','outOfScope':'o',"
                + "'maxAttempts':1,'timeLimitMinutes':5}").replace('\'', '"');
        Files.writeString(root.resolve("contracts").resolve(id + ".json"), json, UTF_8);
    }

    private StageGateSkill skill() {
        return new StageGateSkill(root, runner, new GateCommands("compile-cmd", "all-tests-cmd"),
                new PlanFile(root.resolve("PLAN.md")),
                new LogWriter(root.resolve("LOG.md"), root.resolve("state").resolve("log.checkpoint.json"), clock),
                clock);
    }

    private String log() throws IOException {
        return Files.readString(root.resolve("LOG.md"), UTF_8);
    }

    private byte[] bytes(String name) throws IOException {
        return Files.readAllBytes(root.resolve(name));
    }

    private Path notice(String id) {
        return root.resolve("state").resolve("notices").resolve("stage-gate-" + id + ".txt");
    }

    private long gateHeaders() throws IOException {
        return log().lines().filter(l -> l.startsWith("### ") && l.contains("(stage-gate)")).count();
    }

    private void failing(String command, String output) {
        results.put(command, new TestRunner.TestResult(1, output, false));
    }

    private int cli(ByteArrayOutputStream out, ByteArrayOutputStream err, String... args) {
        return HarnessCli.run(args, root, new PrintStream(out, true, UTF_8), new PrintStream(err, true, UTF_8),
                clock, factory);
    }

    @Test
    void bothPassMarksTasksDoneAndLogsOnce() throws IOException {
        StageGateSkill.Result result = skill().run("P9.S1");
        assertEquals(StageGateSkill.Outcome.LOGGED, result.outcome());
        assertTrue(result.ok());
        PlanFile plan = new PlanFile(root.resolve("PLAN.md"));
        assertEquals(Status.DONE, plan.taskStatus("P9.S1.T1"));
        assertEquals(Status.DONE, plan.taskStatus("P9.S1.T2"));
        assertTrue(log().startsWith(OLD_LINE));
        assertTrue(log().contains("| P9.S1 (stage-gate) |"));
        assertEquals(List.of("stage-test-cmd", "all-tests-cmd"), ran);
        assertEquals(1, gateHeaders());
    }

    @Test
    void secondRunChangesNothing() throws IOException {
        skill().run("P9.S1");
        byte[] logBytes = bytes("LOG.md");
        byte[] planBytes = bytes("PLAN.md");
        StageGateSkill.Result second = skill().run("P9.S1");
        assertEquals(StageGateSkill.Outcome.ALREADY_LOGGED, second.outcome());
        assertTrue(second.ok());
        assertTrue(Arrays.equals(logBytes, bytes("LOG.md")));
        assertTrue(Arrays.equals(planBytes, bytes("PLAN.md")));
        assertEquals(1, gateHeaders());
    }

    @Test
    void stageTestFailureStopsAndWritesNotice() throws IOException {
        failing("stage-test-cmd", "boom");
        byte[] logBytes = bytes("LOG.md");
        byte[] planBytes = bytes("PLAN.md");
        StageGateSkill.Result result = skill().run("P9.S1");
        assertEquals(StageGateSkill.Outcome.FAILED, result.outcome());
        assertFalse(result.ok());
        assertTrue(result.message().contains("stage test"));
        assertEquals(List.of("stage-test-cmd"), ran);
        assertTrue(Arrays.equals(logBytes, bytes("LOG.md")));
        assertTrue(Arrays.equals(planBytes, bytes("PLAN.md")));
        assertTrue(Files.exists(notice("P9.S1")));
        String text = Files.readString(notice("P9.S1"), UTF_8);
        assertTrue(text.contains("FAILED"));
        assertTrue(text.contains("SKILL.md"));
    }

    @Test
    void allTestsFailureLogsNothing() throws IOException {
        failing("all-tests-cmd", "broken");
        byte[] logBytes = bytes("LOG.md");
        StageGateSkill.Result result = skill().run("P9.S1");
        assertEquals(StageGateSkill.Outcome.FAILED, result.outcome());
        assertTrue(result.message().contains("all tests"));
        assertTrue(Arrays.equals(logBytes, bytes("LOG.md")));
        assertEquals(0, gateHeaders());
        assertTrue(Files.exists(notice("P9.S1")));
    }

    @Test
    void timedOutStageTestFails() throws IOException {
        results.put("stage-test-cmd", new TestRunner.TestResult(1, "", true));
        StageGateSkill.Result result = skill().run("P9.S1");
        assertEquals(StageGateSkill.Outcome.FAILED, result.outcome());
        assertTrue(result.message().contains("timed out"));
    }

    @Test
    void laterSuccessRemovesNoticeAndLogsOnce() throws IOException {
        failing("stage-test-cmd", "boom");
        assertEquals(StageGateSkill.Outcome.FAILED, skill().run("P9.S1").outcome());
        assertTrue(Files.exists(notice("P9.S1")));
        results.clear();
        assertEquals(StageGateSkill.Outcome.LOGGED, skill().run("P9.S1").outcome());
        assertFalse(Files.exists(notice("P9.S1")));
        assertEquals(1, gateHeaders());
    }

    @Test
    void failureMessageShowsEndOfLongOutput() throws IOException {
        String output = "x".repeat(4993) + "THE-END";
        assertEquals(5000, output.length());
        failing("stage-test-cmd", output);
        StageGateSkill.Result result = skill().run("P9.S1");
        assertEquals(StageGateSkill.Outcome.FAILED, result.outcome());
        assertTrue(result.message().contains("THE-END"));
        assertTrue(result.message().length() < 2500);
    }

    @Test
    void missingContractFails() throws IOException {
        Files.delete(root.resolve("contracts").resolve("P9.S1.json"));
        StageGateSkill.Result result = skill().run("P9.S1");
        assertEquals(StageGateSkill.Outcome.FAILED, result.outcome());
        assertTrue(result.message().contains("no valid Stage form"));
        assertTrue(Files.exists(notice("P9.S1")));
        assertTrue(ran.isEmpty());
    }

    @Test
    void stageNotInPlanFails() throws IOException {
        writeContract("P9.S2");
        StageGateSkill.Result result = skill().run("P9.S2");
        assertEquals(StageGateSkill.Outcome.FAILED, result.outcome());
        assertTrue(Files.exists(notice("P9.S2")));
        assertTrue(ran.isEmpty());
    }

    @Test
    void invalidIdFailsWithoutNotice() throws IOException {
        StageGateSkill.Result result = skill().run("hello");
        assertEquals(StageGateSkill.Outcome.FAILED, result.outcome());
        assertTrue(result.message().contains("not a Stage ID"));
        assertFalse(Files.exists(notice("hello")));
        assertFalse(Files.exists(root.resolve("state").resolve("notices")));
    }

    @Test
    void skillFileHasFrontMatterAndSections() throws IOException {
        Path file = Path.of("skills/stage-gate/SKILL.md");
        assertTrue(Files.exists(file), "missing " + file.toAbsolutePath());
        String text = Files.readString(file, UTF_8);
        assertEquals("---", text.lines().findFirst().orElse("").strip());
        assertTrue(text.contains("name: stage-gate"));
        assertTrue(text.contains("version: " + StageGateSkill.VERSION));
        assertTrue(text.contains("trigger: harness --skill stage-gate"));
        assertTrue(text.contains("## What it does"));
        assertTrue(text.contains("## How to start it"));
        assertTrue(text.contains("## Idempotency"));
        assertTrue(text.contains("## Recovery"));
    }

    @Test
    void changelogHasVersion() throws IOException {
        Path file = Path.of("skills/stage-gate/CHANGELOG.md");
        assertTrue(Files.exists(file), "missing " + file.toAbsolutePath());
        assertTrue(Files.readString(file, UTF_8).contains("## " + StageGateSkill.VERSION));
    }

    @Test
    void cliRunsSkillAndIsIdempotent() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        assertEquals(0, cli(out, err, "--skill", "stage-gate", "P9.S1"), err.toString(UTF_8));
        assertTrue(out.toString(UTF_8).contains("passed"));
        assertTrue(log().contains("| P9.S1 (stage-gate) |"));
        ByteArrayOutputStream out2 = new ByteArrayOutputStream();
        ByteArrayOutputStream err2 = new ByteArrayOutputStream();
        assertEquals(0, cli(out2, err2, "--skill", "stage-gate", "P9.S1"), err2.toString(UTF_8));
        assertTrue(out2.toString(UTF_8).contains("already logged"));
        assertEquals(1, gateHeaders());
    }

    @Test
    void cliReportsStageTestFailure() {
        failing("stage-test-cmd", "boom");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        assertEquals(1, cli(out, err, "--skill", "stage-gate", "P9.S1"));
        assertTrue(err.toString(UTF_8).contains("stage test"));
    }

    @Test
    void cliRejectsUnknownSkill() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        assertEquals(2, cli(out, err, "--skill", "other", "P9.S1"));
        assertTrue(err.toString(UTF_8).contains("unknown skill"));
    }

    @Test
    void cliNeedsAnId() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        assertEquals(2, cli(out, err, "--skill", "stage-gate"));
    }
}
