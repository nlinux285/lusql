package com.algebra.lusql.harness.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.harness.tools.AgentPolicy;
import com.algebra.lusql.harness.tools.Tool;
import com.algebra.lusql.harness.tools.ToolRegistry;
import com.algebra.lusql.harness.tools.ToolResult;
import com.algebra.lusql.harness.tools.ToolSpec;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class McpServerGatewayTest {

    private final AtomicInteger secretRuns = new AtomicInteger();
    private ToolRegistry registry;

    private static Tool tool(ToolSpec spec, ToolLogic logic) {
        return new Tool() {
            @Override
            public ToolSpec spec() {
                return spec;
            }

            @Override
            public ToolResult run(String agentName, Map<String, Object> arguments) throws Exception {
                return logic.run(arguments);
            }
        };
    }

    interface ToolLogic {
        ToolResult run(Map<String, Object> arguments) throws Exception;
    }

    @BeforeEach
    void setUp() {
        AgentPolicy policy = AgentPolicy.builder()
                .agent("a1", Set.of("echo", "boom", "big"), List.of(), List.of("**"))
                .build();
        registry = new ToolRegistry(policy);
        registry.register(tool(ToolSpec.builder("echo")
                .required("text", ToolSpec.ArgType.STRING)
                .optional("times", ToolSpec.ArgType.INTEGER)
                .optional("loud", ToolSpec.ArgType.BOOLEAN)
                .build(), args -> ToolResult.ok("echo:" + args.get("text"))));
        registry.register(tool(ToolSpec.builder("secret").build(), args -> {
            secretRuns.incrementAndGet();
            return ToolResult.ok("secret");
        }));
        registry.register(tool(ToolSpec.builder("boom").build(), args -> {
            throw new IllegalStateException("kaboom");
        }));
        registry.register(tool(ToolSpec.builder("big").build(), args -> ToolResult.ok("x".repeat(200_000))));
    }

    private static JsonObject ask(McpServer server, String line) {
        String answer = server.handle(line);
        assertNotNull(answer);
        assertFalse(answer.contains("\n"));
        return JsonParser.parseString(answer).getAsJsonObject();
    }

    private static String call(int id, String name, String argsJson) {
        return "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"tools/call\",\"params\":{\"name\":\""
                + name + "\"" + (argsJson == null ? "" : ",\"arguments\":" + argsJson) + "}}";
    }

    @Test
    void listShowsOnlyAllowedToolsWithSchema() {
        McpServer server = new McpServer(registry, "a1");
        JsonObject resp = ask(server, "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}");
        JsonArray tools = resp.getAsJsonObject("result").getAsJsonArray("tools");
        List<String> names = new ArrayList<>();
        tools.forEach(t -> names.add(t.getAsJsonObject().get("name").getAsString()));
        assertEquals(List.of("echo", "boom", "big"), names);

        JsonObject echo = tools.get(0).getAsJsonObject();
        assertTrue(echo.has("description"));
        JsonObject schema = echo.getAsJsonObject("inputSchema");
        assertEquals("object", schema.get("type").getAsString());
        JsonObject props = schema.getAsJsonObject("properties");
        assertEquals("string", props.getAsJsonObject("text").get("type").getAsString());
        assertEquals("integer", props.getAsJsonObject("times").get("type").getAsString());
        assertEquals("boolean", props.getAsJsonObject("loud").get("type").getAsString());
        JsonArray required = schema.getAsJsonArray("required");
        assertEquals(1, required.size());
        assertEquals("text", required.get(0).getAsString());
    }

    @Test
    void unknownAgentListsNoTools() {
        McpServer server = new McpServer(registry, "nobody");
        JsonObject resp = ask(server, "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}");
        assertEquals(0, resp.getAsJsonObject("result").getAsJsonArray("tools").size());
    }

    @Test
    void allowedCallRoundTrips() {
        McpServer server = new McpServer(registry, "a1");
        JsonObject resp = ask(server, call(7, "echo", "{\"text\":\"hi\",\"times\":2}"));
        assertEquals(7, resp.get("id").getAsInt());
        JsonObject result = resp.getAsJsonObject("result");
        assertFalse(result.get("isError").getAsBoolean());
        JsonObject item = result.getAsJsonArray("content").get(0).getAsJsonObject();
        assertEquals("text", item.get("type").getAsString());
        assertEquals("echo:hi", item.get("text").getAsString());
    }

    @Test
    void deniedToolGivesIsErrorAndNeverRuns() {
        McpServer server = new McpServer(registry, "a1");
        JsonObject resp = ask(server, call(2, "secret", "{}"));
        JsonObject result = resp.getAsJsonObject("result");
        assertTrue(result.get("isError").getAsBoolean());
        String text = result.getAsJsonArray("content").get(0).getAsJsonObject().get("text").getAsString();
        assertTrue(text.contains("may not use"));
        assertEquals(0, secretRuns.get());
    }

    @Test
    void unknownToolAndBadArgumentsGiveInvalidParams() {
        McpServer server = new McpServer(registry, "a1");
        assertEquals(-32602, ask(server, call(3, "nope", "{}")).getAsJsonObject("error").get("code").getAsInt());
        assertEquals(-32602, ask(server, call(4, "echo", "{}")).getAsJsonObject("error").get("code").getAsInt());
        assertEquals(-32602, ask(server, call(5, "echo", "{\"text\":5}")).getAsJsonObject("error").get("code").getAsInt());
        assertEquals(-32602, ask(server, call(6, "echo", "[1]")).getAsJsonObject("error").get("code").getAsInt());
        JsonObject noName = ask(server,
                "{\"jsonrpc\":\"2.0\",\"id\":8,\"method\":\"tools/call\",\"params\":{\"name\":3}}");
        assertEquals(-32602, noName.getAsJsonObject("error").get("code").getAsInt());
        assertEquals(8, noName.get("id").getAsInt());
    }

    @Test
    void throwingToolGivesIsErrorAndServerKeepsWorking() {
        McpServer server = new McpServer(registry, "a1");
        JsonObject result = ask(server, call(1, "boom", null)).getAsJsonObject("result");
        assertTrue(result.get("isError").getAsBoolean());
        String text = result.getAsJsonArray("content").get(0).getAsJsonObject().get("text").getAsString();
        assertTrue(text.contains("kaboom"));
        JsonObject again = ask(server, call(2, "echo", "{\"text\":\"ok\"}"));
        assertFalse(again.getAsJsonObject("result").get("isError").getAsBoolean());
    }

    @Test
    void oversizedOutputIsCut() {
        McpServer server = new McpServer(registry, "a1");
        JsonObject result = ask(server, call(1, "big", "{}")).getAsJsonObject("result");
        String text = result.getAsJsonArray("content").get(0).getAsJsonObject().get("text").getAsString();
        assertTrue(text.length() < 200_000);
        assertTrue(text.length() <= 64 * 1024 + 200);
        assertTrue(text.startsWith("xxxx"));
        assertFalse(text.endsWith("xxxx"), "a marker should follow the cut output");
    }
}
