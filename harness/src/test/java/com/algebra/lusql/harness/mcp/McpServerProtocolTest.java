package com.algebra.lusql.harness.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.harness.tools.AgentPolicy;
import com.algebra.lusql.harness.tools.Tool;
import com.algebra.lusql.harness.tools.ToolRegistry;
import com.algebra.lusql.harness.tools.ToolResult;
import com.algebra.lusql.harness.tools.ToolSpec;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class McpServerProtocolTest {

    private static McpServer server() {
        AgentPolicy policy = AgentPolicy.builder()
                .agent("a", Set.of("echo"), List.of(), List.of())
                .build();
        ToolRegistry reg = new ToolRegistry(policy);
        reg.register(new Tool() {
            @Override
            public ToolSpec spec() {
                return ToolSpec.builder("echo").required("text", ToolSpec.ArgType.STRING).build();
            }

            @Override
            public ToolResult run(String agentName, Map<String, Object> arguments) {
                return ToolResult.ok((String) arguments.get("text"));
            }
        });
        return new McpServer(reg, "a");
    }

    private static JsonObject ask(McpServer s, String line) {
        String out = s.handle(line);
        assertNotNull(out, "expected an answer for " + line);
        assertFalse(out.contains("\n"), "answer must be one line");
        JsonObject o = JsonParser.parseString(out).getAsJsonObject();
        assertEquals("2.0", o.get("jsonrpc").getAsString());
        return o;
    }

    private static int code(JsonObject o) {
        assertTrue(o.has("error"), "expected error: " + o);
        return o.getAsJsonObject("error").get("code").getAsInt();
    }

    @Test
    void initializeAnswersServerInfoAndCapabilities() {
        JsonObject o = ask(server(), "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{}}");
        assertEquals(1, o.get("id").getAsInt());
        JsonObject r = o.getAsJsonObject("result");
        assertTrue(r.has("protocolVersion"));
        assertEquals("lusql-harness", r.getAsJsonObject("serverInfo").get("name").getAsString());
        assertTrue(r.getAsJsonObject("serverInfo").has("version"));
        assertTrue(r.getAsJsonObject("capabilities").has("tools"));
    }

    @Test
    void pingAnswersEmptyResult() {
        JsonObject o = ask(server(), "{\"jsonrpc\":\"2.0\",\"id\":\"p1\",\"method\":\"ping\"}");
        assertEquals("p1", o.get("id").getAsString());
        assertTrue(o.has("result"));
    }

    @Test
    void notificationGetsNoAnswer() {
        assertNull(server().handle("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}"));
    }

    @Test
    void brokenJsonGivesParseError() {
        JsonObject o = ask(server(), "{not json");
        assertEquals(-32700, code(o));
        assertTrue(o.get("id").isJsonNull());
    }

    @Test
    void wrongJsonrpcGivesInvalidRequest() {
        JsonObject o = ask(server(), "{\"jsonrpc\":\"1.0\",\"id\":5,\"method\":\"ping\"}");
        assertEquals(-32600, code(o));
        assertEquals(5, o.get("id").getAsInt());
    }

    @Test
    void missingJsonrpcGivesInvalidRequest() {
        assertEquals(-32600, code(ask(server(), "{\"id\":5,\"method\":\"ping\"}")));
    }

    @Test
    void notAnObjectGivesInvalidRequest() {
        assertEquals(-32600, code(ask(server(), "[1,2]")));
    }

    @Test
    void missingMethodGivesInvalidRequest() {
        JsonObject o = ask(server(), "{\"jsonrpc\":\"2.0\",\"id\":7}");
        assertEquals(-32600, code(o));
        assertEquals(7, o.get("id").getAsInt());
    }

    @Test
    void nonStringMethodGivesInvalidRequest() {
        assertEquals(-32600, code(ask(server(), "{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":3}")));
    }

    @Test
    void unknownMethodGivesMethodNotFound() {
        JsonObject o = ask(server(), "{\"jsonrpc\":\"2.0\",\"id\":\"x\",\"method\":\"nope\"}");
        assertEquals(-32601, code(o));
        assertEquals("x", o.get("id").getAsString());
    }

    @Test
    void idsAreEchoed() {
        McpServer s = server();
        assertEquals(42, ask(s, "{\"jsonrpc\":\"2.0\",\"id\":42,\"method\":\"ping\"}").get("id").getAsInt());
        assertEquals("abc", ask(s, "{\"jsonrpc\":\"2.0\",\"id\":\"abc\",\"method\":\"ping\"}").get("id").getAsString());
        assertTrue(ask(s, "{\"jsonrpc\":\"2.0\",\"id\":null,\"method\":\"ping\"}").get("id").isJsonNull());
    }

    @Test
    void stdioLoopAnswersTwoRequestsInOrder() throws Exception {
        String input = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}\n"
                + "\n"
                + "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}\n"
                + "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\","
                + "\"params\":{\"name\":\"echo\",\"arguments\":{\"text\":\"hi\"}}}\n";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        new McpStdioLoop(server()).run(new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8)), out);
        String[] lines = out.toString(StandardCharsets.UTF_8).split("\n");
        assertEquals(2, lines.length);
        assertEquals(1, JsonParser.parseString(lines[0]).getAsJsonObject().get("id").getAsInt());
        JsonObject second = JsonParser.parseString(lines[1]).getAsJsonObject();
        assertEquals(2, second.get("id").getAsInt());
        assertEquals("hi", second.getAsJsonObject("result").getAsJsonArray("content")
                .get(0).getAsJsonObject().get("text").getAsString());
    }
}
