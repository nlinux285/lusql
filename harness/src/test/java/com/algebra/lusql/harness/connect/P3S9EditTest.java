package com.algebra.lusql.harness.connect;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.harness.agents.FakeModel;
import com.algebra.lusql.harness.contract.ModelTier;
import com.algebra.lusql.harness.contract.StageContract;
import com.algebra.lusql.harness.runtime.Action;
import com.algebra.lusql.harness.runtime.ActionException;
import com.algebra.lusql.harness.runtime.ActionParser;
import com.algebra.lusql.harness.runtime.AgentLoop;
import com.algebra.lusql.harness.runtime.FileAccess;
import com.algebra.lusql.harness.runtime.LoopLimits;
import com.algebra.lusql.harness.runtime.LoopResult;
import com.algebra.lusql.harness.runtime.ProjectFiles;
import com.algebra.lusql.harness.runtime.PromptBuilder;
import com.algebra.lusql.harness.runtime.RunOutcome;
import com.algebra.lusql.harness.tools.AgentPolicy;
import com.algebra.lusql.harness.tools.EditFileTool;
import com.algebra.lusql.harness.tools.PathGuard;
import com.algebra.lusql.harness.tools.ToolResult;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** P3.S9: the edit_file action and the EditFileTool. */
class P3S9EditTest {

    @TempDir
    Path root;

    private final Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);

    private final StageContract contract = new StageContract("P9.S2", "edit a file", "harness-agent", ModelTier.MID,
            List.of("src/**"), "i", List.of(), "cmd", "none", 3, 25);

    private final LoopLimits limits = new LoopLimits(5, Duration.ofMinutes(25), 1_000_000, 2, Duration.ofMinutes(1));

    // ---------- helpers ----------

    private static String json(String singleQuoted) {
        return singleQuoted.replace('\'', '"');
    }

    private EditFileTool tool() throws Exception {
        PathGuard guard = new PathGuard(root);
        AgentPolicy policy = AgentPolicy.builder().agent("a", Set.of("edit_file"), List.of("src/**"), List.of()).build();
        return new EditFileTool(guard, policy);
    }

    private ToolResult edit(String path, String oldText, String newText) throws Exception {
        Map<String, Object> args = new HashMap<>();
        args.put("path", path);
        args.put("old_text", oldText);
        args.put("new_text", newText);
        return tool().run("a", args);
    }

    private Path file(String rel, String content) throws Exception {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, content, StandardCharsets.UTF_8);
        return p;
    }

    private static String text(Path p) throws Exception {
        return Files.readString(p, StandardCharsets.UTF_8);
    }

    // ---------- TOOL tests ----------

    @Test
    void oneMatchIsReplacedAndTheRestIsIdenticalWithWindowsLineEndings() throws Exception {
        Path p = file("src/w.txt", "line1\r\nold piece\r\nline3\r\n");
        ToolResult r = edit("src/w.txt", "old piece", "new piece");
        assertTrue(r.isOk(), r.output());
        assertTrue(r.output().contains("replaced 1 piece"), r.output());
        assertArrayEquals("line1\r\nnew piece\r\nline3\r\n".getBytes(StandardCharsets.UTF_8), Files.readAllBytes(p));
    }

    @Test
    void multiLineOldTextWorks() throws Exception {
        Path p = file("src/m.txt", "a\nb\nc\n");
        ToolResult r = edit("src/m.txt", "a\nb", "x");
        assertTrue(r.isOk(), r.output());
        assertEquals("x\nc\n", text(p));
    }

    @Test
    void emptyNewTextDeletesThePiece() throws Exception {
        Path p = file("src/d.txt", "keep DELETE keep");
        ToolResult r = edit("src/d.txt", "DELETE ", "");
        assertTrue(r.isOk(), r.output());
        assertEquals("keep keep", text(p));
    }

    @Test
    void noMatchFailsAndChangesNothing() throws Exception {
        Path p = file("src/n.txt", "hello world");
        ToolResult r = edit("src/n.txt", "absent", "x");
        assertFalse(r.isOk());
        assertEquals(ToolResult.ErrorClass.FAILED, r.error());
        assertEquals("hello world", text(p));
    }

    @Test
    void twoMatchesFailAndChangeNothing() throws Exception {
        Path p = file("src/t.txt", "foo bar foo");
        ToolResult r = edit("src/t.txt", "foo", "baz");
        assertEquals(ToolResult.ErrorClass.FAILED, r.error());
        assertTrue(r.output().contains("2 times"), r.output());
        assertEquals("foo bar foo", text(p));
    }

    @Test
    void overlappingMatchesFail() throws Exception {
        Path p = file("src/o.txt", "aaa");
        ToolResult r = edit("src/o.txt", "aa", "b");
        assertEquals(ToolResult.ErrorClass.FAILED, r.error());
        assertEquals("aaa", text(p));
    }

    @Test
    void emptyOldTextIsInvalid() throws Exception {
        file("src/e.txt", "abc");
        ToolResult r = edit("src/e.txt", "", "x");
        assertEquals(ToolResult.ErrorClass.INVALID_ARGS, r.error());
    }

    @Test
    void missingFileFails() throws Exception {
        Files.createDirectories(root.resolve("src"));
        ToolResult r = edit("src/missing.txt", "a", "b");
        assertEquals(ToolResult.ErrorClass.FAILED, r.error());
    }

    @Test
    void pathOutsideTheWritablePatternIsDenied() throws Exception {
        Path p = file("docs/x.txt", "docs text");
        ToolResult r = edit("docs/x.txt", "docs", "hacked");
        assertEquals(ToolResult.ErrorClass.DENIED, r.error());
        assertEquals("docs text", text(p));
    }

    @Test
    void parentPathIsDenied() throws Exception {
        ToolResult r = edit("../x.txt", "a", "b");
        assertEquals(ToolResult.ErrorClass.DENIED, r.error());
    }

    @Test
    void envFileIsDenied() throws Exception {
        file("src/.env", "KEY=1");
        ToolResult r = edit("src/.env", "KEY=1", "KEY=2");
        assertEquals(ToolResult.ErrorClass.DENIED, r.error());
    }

    @Test
    void secretRedactorSourceCanBeEdited() throws Exception {
        Path p = file("src/SecretRedactor.java", "class SecretRedactor { int a; }");
        ToolResult r = edit("src/SecretRedactor.java", "int a;", "int b;");
        assertTrue(r.isOk(), r.output());
        assertEquals("class SecretRedactor { int b; }", text(p));
    }

    @Test
    void specHasNameAndThreeArguments() throws Exception {
        assertEquals("edit_file", EditFileTool.NAME);
        String spec = String.valueOf(tool().spec());
        assertTrue(spec.contains("edit_file"), spec);
        assertTrue(spec.contains("path"), spec);
        assertTrue(spec.contains("old_text"), spec);
        assertTrue(spec.contains("new_text"), spec);
    }

    // ---------- LOOP tests ----------

    private LoopResult run(FileAccess files, FakeModel model) {
        AgentLoop loop = new AgentLoop(model, files, null, written -> Optional.empty(), clock);
        return loop.run(contract, limits);
    }

    private static String editAnswer(String path, String oldText, String newText) {
        return json("{'action':'edit_file','path':'" + path + "','old_text':'" + oldText + "','new_text':'" + newText + "'}");
    }

    private static String done(String summary) {
        return json("{'action':'done','summary':'" + summary + "'}");
    }

    private FileAccess gateway() {
        return GatewayFiles.forPatterns(root, "harness-agent", List.of("src/**"));
    }

    @Test
    void theLoopCompletesAnEdit() throws Exception {
        FileAccess files = gateway();
        files.write("src/a.txt", "one\ntwo\nthree\n");
        FakeModel model = new FakeModel().reply(editAnswer("src/a.txt", "two", "TWO")).reply(done("edited"));
        LoopResult result = run(files, model);
        assertEquals(RunOutcome.COMPLETED, result.outcome(), result.message());
        assertEquals("one\nTWO\nthree\n", text(root.resolve("src/a.txt")));
        assertTrue(result.filesWritten().contains("src/a.txt"));
    }

    @Test
    void anEditThatDoesNotMatchLetsTheRunContinue() throws Exception {
        FileAccess files = gateway();
        files.write("src/a.txt", "one\ntwo\nthree\n");
        String observation = files.edit("src/a.txt", "absent", "x");
        assertTrue(observation.startsWith("error:"), observation);
        FakeModel model = new FakeModel().reply(editAnswer("src/a.txt", "absent", "x")).reply(done("gave up"));
        LoopResult result = run(files, model);
        assertEquals(RunOutcome.COMPLETED, result.outcome(), result.message());
        assertEquals("one\ntwo\nthree\n", text(root.resolve("src/a.txt")));
        assertFalse(result.filesWritten().contains("src/a.txt"));
    }

    @Test
    void anEditOutsideThePatternsIsFatal() throws Exception {
        Path p = file("docs/x.txt", "docs text");
        FakeModel model = new FakeModel().reply(editAnswer("docs/x.txt", "docs", "hacked")).reply(done("never"));
        LoopResult result = run(gateway(), model);
        assertEquals(RunOutcome.FATAL_FAILURE, result.outcome());
        assertEquals("docs text", text(p));
    }

    @Test
    void anEditOfEnvIsFatal() throws Exception {
        Path p = file(".env", "KEY=1");
        FakeModel model = new FakeModel().reply(editAnswer(".env", "KEY=1", "KEY=2")).reply(done("never"));
        LoopResult result = run(gateway(), model);
        assertEquals(RunOutcome.FATAL_FAILURE, result.outcome());
        assertEquals("KEY=1", text(p));
    }

    @Test
    void theParserReadsAnEditFileAnswer() {
        Action action = ActionParser.parse(editAnswer("src/a.txt", "old", "new"));
        assertTrue(action instanceof Action.EditFile);
        Action.EditFile edit = (Action.EditFile) action;
        assertEquals("src/a.txt", edit.path());
        assertEquals("old", edit.oldText());
        assertEquals("new", edit.newText());
    }

    @Test
    void anEditFileAnswerWithoutNewTextIsRefused() {
        assertThrows(ActionException.class,
                () -> ActionParser.parse(json("{'action':'edit_file','path':'src/a.txt','old_text':'old'}")));
    }

    @Test
    void theUnknownActionMessageListsEditFile() {
        ActionException e = assertThrows(ActionException.class,
                () -> ActionParser.parse(json("{'action':'fly'}")));
        assertTrue(e.getMessage().contains("edit_file"), e.getMessage());
    }

    @Test
    void thePromptMentionsEditFile() {
        String prompt = PromptBuilder.build(contract, List.of());
        assertTrue(prompt.contains("edit_file"));
        assertTrue(prompt.contains("Answer with exactly ONE JSON object"));
    }

    @Test
    void aFileAccessWithoutEditRefuses() throws Exception {
        file("src/a.txt", "abc");
        FileAccess files = new ProjectFiles(root, List.of("src/**"));
        assertThrows(ActionException.class, () -> files.edit("src/a.txt", "a", "b"));
        assertEquals("abc", text(root.resolve("src/a.txt")));
    }
}
