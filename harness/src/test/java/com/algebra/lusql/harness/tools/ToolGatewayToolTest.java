package com.algebra.lusql.harness.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ToolGatewayToolTest {

    /** Fake process runner: records commands, starts no process. */
    static final class FakeRunner implements ProcessRunner {
        final List<List<String>> commands = new ArrayList<>();
        int exitCode = 0;

        @Override
        public Outcome run(List<String> command, Path workingDirectory, long timeoutSeconds) {
            commands.add(List.copyOf(command));
            return new Outcome(exitCode, "fake output", false);
        }
    }

    private static final List<String> GRADLE = List.of("gradlew", "test");

    @TempDir
    Path root;

    private FakeRunner runner;
    private ToolRegistry registry;

    @BeforeEach
    void setUp() {
        runner = new FakeRunner();
        StandardTools tools = new StandardTools(new PathGuard(root), AgentPolicy.standard(), runner,
                GRADLE, Map.of("lint", List.of("lint-cmd", "--all")), 60);
        registry = StandardTools.standardRegistry(tools);
    }

    private static Map<String, Object> args(Object... kv) {
        Map<String, Object> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    // ---------- registry and check order ----------

    @Test
    void onlyTheFourStandardToolsAreRegistered() {
        assertEquals(Set.of("read_file", "write_file", "run_gradle_test", "run_script"), registry.toolNames());
    }

    @Test
    void unknownToolComesFirst() {
        ToolResult r = registry.call("nobody", "run_command", args("cmd", "rm -rf /"));
        assertFalse(r.isOk());
        assertEquals(ToolResult.ErrorClass.UNKNOWN_TOOL, r.error());
        assertEquals(ToolResult.ErrorClass.UNKNOWN_TOOL, registry.call("docs-agent", null, null).error());
        assertTrue(runner.commands.isEmpty());
    }

    @Test
    void deniedBeforeArgumentCheck() {
        assertEquals(ToolResult.ErrorClass.DENIED,
                registry.call("docs-agent", "run_gradle_test", args("wrong", 1)).error());
        assertEquals(ToolResult.ErrorClass.DENIED,
                registry.call("unknown-agent", "read_file", args("path", "README.md")).error());
        assertEquals(ToolResult.ErrorClass.DENIED,
                registry.call(null, "read_file", args("path", "README.md")).error());
        assertTrue(runner.commands.isEmpty());
    }

    @Test
    void invalidArgsMissingExtraOrWrongType() {
        assertEquals(ToolResult.ErrorClass.INVALID_ARGS,
                registry.call("docs-agent", "read_file", args()).error());
        assertEquals(ToolResult.ErrorClass.INVALID_ARGS,
                registry.call("docs-agent", "read_file", null).error());
        assertEquals(ToolResult.ErrorClass.INVALID_ARGS,
                registry.call("docs-agent", "read_file", args("path", "a.md", "extra", "x")).error());
        assertEquals(ToolResult.ErrorClass.INVALID_ARGS,
                registry.call("docs-agent", "read_file", args("path", 5)).error());
        assertEquals(ToolResult.ErrorClass.INVALID_ARGS,
                registry.call("docs-agent", "write_file", args("path", "a.md")).error());
        assertFalse(Files.exists(root.resolve("a.md")));
    }

    @Test
    void schemaTypes() {
        ToolSpec spec = ToolSpec.builder("t")
                .required("n", ToolSpec.ArgType.INTEGER)
                .optional("b", ToolSpec.ArgType.BOOLEAN)
                .build();
        assertEquals(null, spec.validate(args("n", 3)));
        assertEquals(null, spec.validate(args("n", 3L, "b", true)));
        assertEquals(null, spec.validate(args("n", 3.0)));
        assertTrue(spec.validate(args("n", 3.5)) != null);
        assertTrue(spec.validate(args("n", "3")) != null);
        assertTrue(spec.validate(args("n", 3, "b", "true")) != null);
        assertTrue(spec.validate(args()) != null);
    }

    @Test
    void toolExceptionsAndNullResultsBecomeFailed() {
        AgentPolicy policy = AgentPolicy.builder().agent("a", Set.of("boom", "nothing"), List.of(), List.of()).build();
        ToolRegistry reg = new ToolRegistry(policy);
        reg.register(new Tool() {
            public ToolSpec spec() {
                return ToolSpec.builder("boom").build();
            }

            public ToolResult run(String agentName, Map<String, Object> arguments) {
                throw new IllegalStateException("kaput");
            }
        });
        reg.register(new Tool() {
            public ToolSpec spec() {
                return ToolSpec.builder("nothing").build();
            }

            public ToolResult run(String agentName, Map<String, Object> arguments) {
                return null;
            }
        });
        assertEquals(ToolResult.ErrorClass.FAILED, reg.call("a", "boom", Map.of()).error());
        assertEquals(ToolResult.ErrorClass.FAILED, reg.call("a", "nothing", Map.of()).error());
        assertThrows(IllegalArgumentException.class, () -> reg.register(new Tool() {
            public ToolSpec spec() {
                return ToolSpec.builder("boom").build();
            }

            public ToolResult run(String agentName, Map<String, Object> arguments) {
                return ToolResult.ok("");
            }
        }));
    }

    @Test
    void toolResultShape() {
        ToolResult ok = ToolResult.ok("done");
        assertTrue(ok.isOk());
        assertEquals(ToolResult.ErrorClass.NONE, ok.error());
        assertEquals("done", ok.output());
        assertThrows(IllegalArgumentException.class, () -> ToolResult.error(ToolResult.ErrorClass.NONE, "x"));
        assertFalse(ToolResult.failed("x").isOk());
    }

    // ---------- path guard ----------

    @Test
    void pathGuardRefusesEscapes() {
        PathGuard guard = new PathGuard(root);
        for (String bad : List.of("/etc/passwd", "\\windows\\x", "C:/x.txt", "c:\\x.txt", "\\\\server\\share\\x",
                "..", "../x", "a/../../x", "a\\..\\..\\x", "docs/../x", "", "   ", ".")) {
            assertThrows(PathGuard.PathRefusedException.class, () -> guard.resolve(bad), bad);
        }
    }

    @Test
    void pathGuardResolvesInsideRoot() throws Exception {
        PathGuard guard = new PathGuard(root);
        Path p = guard.resolve("docs/guide.md");
        assertTrue(p.startsWith(guard.root()));
        assertEquals("docs/guide.md", guard.relativeName(p));
        assertEquals("docs/a.md", guard.relativeName(guard.resolve("docs\\a.md")));
    }

    // ---------- policy ----------

    @Test
    void standardPolicyWriteRules() {
        AgentPolicy p = AgentPolicy.standard();
        assertTrue(p.mayWrite("docs-agent", "README.md"));
        assertTrue(p.mayWrite("docs-agent", "harness/NOTES.md"));
        assertTrue(p.mayWrite("docs-agent", "docs/design/x.txt"));
        assertFalse(p.mayWrite("docs-agent", "src/main/java/A.java"));
        assertFalse(p.mayWrite("docs-agent", "src/README.md"));
        assertFalse(p.mayWrite("docs-agent", "harness/src/main/java/x/README.md"));
        assertFalse(p.mayWrite("docs-agent", "build.gradle"));

        assertTrue(p.mayWrite("parser-agent", "src/main/java/com/algebra/lusql/parser/Parser.java"));
        assertTrue(p.mayWrite("parser-agent", "src/test/java/com/algebra/lusql/parser/ParserTest.java"));
        assertTrue(p.mayWrite("parser-agent", "engine/src/main/java/com/algebra/lusql/parser/Lexer.java"));
        assertFalse(p.mayWrite("parser-agent", "src/main/java/com/algebra/lusql/storage/Page.java"));
        assertFalse(p.mayWrite("parser-agent", "src/test/java/com/algebra/lusql/storage/PageTest.java"));
        assertFalse(p.mayWrite("parser-agent", "README.md"));

        assertFalse(p.mayWrite("stranger", "README.md"));
        assertFalse(p.mayUseTool("stranger", "read_file"));
        assertFalse(p.mayUseTool("docs-agent", "run_script"));
    }

    // ---------- read_file / write_file ----------

    @Test
    void readFileInsideProject() throws Exception {
        Files.writeString(root.resolve("PLAN.md"), "plan text", StandardCharsets.UTF_8);
        ToolResult r = registry.call("docs-agent", "read_file", args("path", "PLAN.md"));
        assertTrue(r.isOk(), r.toString());
        assertEquals("plan text", r.output());
        assertEquals(ToolResult.ErrorClass.FAILED,
                registry.call("docs-agent", "read_file", args("path", "missing.md")).error());
        assertEquals(ToolResult.ErrorClass.DENIED,
                registry.call("docs-agent", "read_file", args("path", "../outside.txt")).error());
    }

    @Test
    void docsAgentWritesDocsButNotSrc() throws Exception {
        ToolResult ok = registry.call("docs-agent", "write_file", args("path", "docs/new/guide.md", "content", "hi"));
        assertTrue(ok.isOk(), ok.toString());
        assertEquals("hi", Files.readString(root.resolve("docs/new/guide.md"), StandardCharsets.UTF_8));

        ToolResult denied = registry.call("docs-agent", "write_file",
                args("path", "src/main/java/A.java", "content", "class A {}"));
        assertEquals(ToolResult.ErrorClass.DENIED, denied.error());
        assertFalse(Files.exists(root.resolve("src/main/java/A.java")));

        assertEquals(ToolResult.ErrorClass.DENIED, registry.call("docs-agent", "write_file",
                args("path", "../escape.md", "content", "x")).error());
        assertEquals(ToolResult.ErrorClass.DENIED, registry.call("docs-agent", "write_file",
                args("path", root.resolve("abs.md").toString(), "content", "x")).error());
        assertFalse(Files.exists(root.resolve("abs.md")));
    }

    @Test
    void parserAgentWritesParserButNotStorage() {
        String parser = "src/main/java/com/algebra/lusql/parser/Parser.java";
        String storage = "src/main/java/com/algebra/lusql/storage/Page.java";
        assertTrue(registry.call("parser-agent", "write_file", args("path", parser, "content", "x")).isOk());
        assertTrue(Files.exists(root.resolve(parser)));
        assertEquals(ToolResult.ErrorClass.DENIED,
                registry.call("parser-agent", "write_file", args("path", storage, "content", "x")).error());
        assertFalse(Files.exists(root.resolve(storage)));
    }

    // ---------- process tools ----------

    @Test
    void runGradleTestRunsOnlyTheGradleCommandWithFilter() {
        ToolResult r = registry.call("parser-agent", "run_gradle_test", args("filter", "*ParserTest"));
        assertTrue(r.isOk(), r.toString());
        assertEquals(List.of(List.of("gradlew", "test", "--tests", "*ParserTest")), runner.commands);
    }

    @Test
    void runGradleTestRejectsInjection() {
        for (String bad : List.of("x; rm -rf /", "a && b", "a|b", "--init-script=evil", "a b", "")) {
            ToolResult r = registry.call("parser-agent", "run_gradle_test", args("filter", bad));
            assertFalse(r.isOk(), bad);
        }
        assertTrue(runner.commands.isEmpty());
    }

    @Test
    void failingProcessIsNotOk() {
        runner.exitCode = 1;
        ToolResult r = registry.call("parser-agent", "run_gradle_test", args("filter", "X"));
        assertFalse(r.isOk());
        assertEquals(1, runner.commands.size());
    }

    @Test
    void runScriptRunsOnlyAllowedScripts() {
        ToolResult r = registry.call("test-agent", "run_script", args("name", "lint"));
        assertTrue(r.isOk(), r.toString());
        assertEquals(List.of(List.of("lint-cmd", "--all")), runner.commands);

        runner.commands.clear();
        for (String bad : List.of("rm", "lint; rm -rf /", "../lint", "powershell", "")) {
            assertFalse(registry.call("test-agent", "run_script", args("name", bad)).isOk(), bad);
        }
        assertTrue(runner.commands.isEmpty());
    }
}
