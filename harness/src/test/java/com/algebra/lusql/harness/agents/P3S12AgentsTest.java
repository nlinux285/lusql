package com.algebra.lusql.harness.agents;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.harness.approval.StartRefusedException;
import com.algebra.lusql.harness.connect.GatewayFiles;
import com.algebra.lusql.harness.contract.ModelTier;
import com.algebra.lusql.harness.contract.StageContract;
import com.algebra.lusql.harness.runtime.ActionException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Tests for the specialist agent registry of Stage P3.S12. */
class P3S12AgentsTest {

    private static final Path REAL = Path.of("..", "harness", "agents.json");

    @TempDir
    Path root;

    private static AgentRegistry real() throws Exception {
        return AgentRegistry.load(REAL);
    }

    private static String q(String s) {
        return s.replace('\'', '"');
    }

    private static String agent(String name, String role, String tier, String tools, String writable) {
        return "{'name':'" + name + "','role':'" + role + "','minTier':'" + tier
                + "','tools':" + tools + ",'writable':" + writable + "}";
    }

    private static String doc(String agents) {
        return q("{'version':1,'agents':[" + agents + "]}");
    }

    private static String ok() {
        return agent("a-agent", "r", "mid", "['read_file']", "['docs/**']");
    }

    private static void bad(String text) {
        assertThrows(IllegalArgumentException.class, () -> AgentRegistry.parse(text), text);
    }

    private void copyReal() throws Exception {
        Files.createDirectories(root.resolve("harness"));
        Files.copy(REAL, root.resolve("harness/agents.json"), StandardCopyOption.REPLACE_EXISTING);
    }

    private static StageContract contract(String agent) {
        return new StageContract("P9.S9", "goal", agent, ModelTier.LIGHT, List.of("docs/a.md"),
                "interface", List.of(), "cmd", "out of scope", 1, 5);
    }

    @Test
    void realFileLoads() throws Exception {
        AgentRegistry r = real();
        assertEquals(List.of("parser-agent", "engine-agent", "storage-agent", "harness-agent",
                "test-agent", "ui-agent", "docs-agent"), r.names());
        assertEquals(ModelTier.STRONG, r.find("engine-agent").orElseThrow().minTier());
        assertEquals(ModelTier.STRONG, r.find("harness-agent").orElseThrow().minTier());
        assertEquals(ModelTier.LIGHT, r.find("docs-agent").orElseThrow().minTier());
        assertEquals(ModelTier.LIGHT, r.find("ui-agent").orElseThrow().minTier());
        assertEquals(ModelTier.MID, r.find("parser-agent").orElseThrow().minTier());
        assertEquals(ModelTier.MID, r.find("storage-agent").orElseThrow().minTier());
        assertEquals(ModelTier.MID, r.find("test-agent").orElseThrow().minTier());
        for (String n : r.names()) {
            assertFalse(r.find(n).orElseThrow().role().isBlank(), n);
        }
    }

    @Test
    void everyContractPasses() throws Exception {
        AgentRegistry r = real();
        List<Path> files;
        try (Stream<Path> s = Files.list(Path.of("..", "contracts"))) {
            files = s.filter(p -> p.getFileName().toString().endsWith(".json"))
                    .filter(p -> !p.getFileName().toString().equals("P1.S1.json"))
                    .sorted()
                    .toList();
        }
        int checked = 0;
        for (Path p : files) {
            StageContract c = StageContract.load(p);
            assertEquals(List.of(), r.check(c), p.toString());
            checked++;
        }
        assertTrue(checked >= 20, "only " + checked + " contracts checked");
    }

    @Test
    void unknownAgent() throws Exception {
        List<String> problems = real().check("banana-agent", ModelTier.STRONG, List.of("a.txt"));
        assertEquals(1, problems.size());
        assertTrue(problems.get(0).contains("unknown agent"));
        assertTrue(problems.get(0).contains("banana-agent"));
    }

    @Test
    void folders() throws Exception {
        AgentRegistry r = real();
        assertEquals(List.of(), r.check("storage-agent", ModelTier.STRONG, List.of(
                "src/main/java/com/algebra/lusql/catalog/Type.java",
                "src/test/java/com/algebra/lusql/catalog/TypeTest.java")));
        List<String> p = r.check("storage-agent", ModelTier.STRONG,
                List.of("src/main/java/com/algebra/lusql/parser/Parser.java"));
        assertEquals(1, p.size());
        assertTrue(p.get(0).contains("may not write"));
        assertTrue(p.get(0).contains("src/main/java/com/algebra/lusql/parser/Parser.java"));
        assertFalse(r.check("docs-agent", ModelTier.LIGHT, List.of("src/main/java/x/A.java")).isEmpty());
        assertEquals(List.of(), r.check("docs-agent", ModelTier.LIGHT, List.of("docs/grammar.md")));
        assertEquals(List.of(), r.check("harness-agent", ModelTier.STRONG,
                List.of("harness/src/main/java/x/A.java", "docs/a.md")));
        assertFalse(r.check("parser-agent", ModelTier.STRONG,
                List.of("src/main/java/com/algebra/lusql/storage/S.java")).isEmpty());
        String sneaky = "docs/" + ".." + "/src/A.java";
        List<String> s = r.check("docs-agent", ModelTier.LIGHT, List.of(sneaky));
        assertFalse(s.isEmpty());
        assertTrue(s.get(0).contains("may not write"));
    }

    @Test
    void tiers() throws Exception {
        AgentRegistry r = real();
        List<String> file = List.of("src/main/java/com/algebra/lusql/engine/E.java");
        List<String> p = r.check("engine-agent", ModelTier.MID, file);
        assertEquals(1, p.size());
        assertTrue(p.get(0).contains("tier"));
        assertEquals(List.of(), r.check("engine-agent", ModelTier.STRONG, file));
        assertEquals(List.of(), r.check("docs-agent", ModelTier.STRONG, List.of("docs/a.md")));
    }

    @Test
    void parseIsStrict() {
        bad("not json");
        bad("[]");
        bad(q("{'version':2,'agents':[" + ok() + "]}"));
        bad(q("{'version':1,'extra':true,'agents':[" + ok() + "]}"));
        bad(q("{'version':1,'agents':[{'name':'a-agent','role':'r','minTier':'mid',"
                + "'tools':['read_file'],'writable':['docs/**'],'color':'red'}]}"));
        bad(doc(""));
        bad(doc(ok() + "," + ok()));
        bad(doc(agent("a-agent", " ", "mid", "['read_file']", "['docs/**']")));
        bad(doc(agent("a-agent", "r", "huge", "['read_file']", "['docs/**']")));
        bad(doc(agent("a-agent", "r", "mid", "[]", "['docs/**']")));
        bad(doc(agent("a-agent", "r", "mid", "['run_everything']", "['docs/**']")));
        bad(doc(agent("a-agent", "r", "mid", "['read_file']", "[]")));
        AgentRegistry r = AgentRegistry.parse(doc(ok()));
        assertEquals(List.of("a-agent"), r.names());
    }

    @Test
    void toolsFor() throws Exception {
        copyReal();
        assertEquals(Set.of("read_file", "write_file"), AgentRegistry.toolsFor(root, "docs-agent"));
        assertEquals(AgentRegistry.DEFAULT_TOOLS, AgentRegistry.toolsFor(root, "harness-agent"));
        assertEquals(AgentRegistry.DEFAULT_TOOLS, AgentRegistry.toolsFor(root, "banana-agent"));
        Path empty = Files.createTempDirectory("p3s12-empty");
        assertEquals(AgentRegistry.DEFAULT_TOOLS, AgentRegistry.toolsFor(empty, "docs-agent"));
        Files.writeString(root.resolve("harness/agents.json"), "{");
        assertThrows(IllegalStateException.class, () -> AgentRegistry.toolsFor(root, "docs-agent"));
    }

    @Test
    void enforce() throws Exception {
        AgentRegistry.enforce(root, contract("docs-agent"));
        AgentRegistry.enforce(root, contract("banana-agent"));
        copyReal();
        AgentRegistry.enforce(root, contract("docs-agent"));
        StartRefusedException e = assertThrows(StartRefusedException.class,
                () -> AgentRegistry.enforce(root, contract("banana-agent")));
        assertTrue(e.getMessage().contains("cannot start P9.S9"));
        assertTrue(e.getMessage().contains("unknown agent"));
        Files.writeString(root.resolve("harness/agents.json"), "{");
        StartRefusedException broken = assertThrows(StartRefusedException.class,
                () -> AgentRegistry.enforce(root, contract("docs-agent")));
        assertTrue(broken.getMessage().contains("agents.json"));
    }

    @Test
    void gatewayOffersOnlyAgentTools() throws Exception {
        Path work = Files.createTempDirectory("p3s12-work");
        GatewayFiles files = GatewayFiles.forPatterns(work, "docs-agent", List.of("a.md"),
                Set.of("read_file", "write_file"));
        files.write("a.md", "hello");
        assertTrue(String.valueOf(files.read("a.md")).contains("hello"));
        assertThrows(ActionException.class, () -> files.edit("a.md", "hello", "bye"));
        GatewayFiles all = GatewayFiles.forPatterns(work, "docs-agent", List.of("a.md"));
        all.edit("a.md", "hello", "bye");
        assertTrue(String.valueOf(all.read("a.md")).contains("bye"));
    }
}
