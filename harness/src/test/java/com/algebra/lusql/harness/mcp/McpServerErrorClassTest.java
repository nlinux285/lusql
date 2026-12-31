package com.algebra.lusql.harness.mcp;

import com.algebra.lusql.harness.tools.AgentPolicy;
import com.algebra.lusql.harness.tools.Tool;
import com.algebra.lusql.harness.tools.ToolRegistry;
import com.algebra.lusql.harness.tools.ToolResult;
import com.algebra.lusql.harness.tools.ToolSpec;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class McpServerErrorClassTest {

    static Tool tool(String name, ToolSpec spec, java.util.function.Function<Map<String, Object>, ToolResult> body) {
        return new Tool() {
            @Override
            public ToolSpec spec() {
                return spec;
            }

            @Override
            public ToolResult run(String agentName, Map<String, Object> arguments) {
                return body.apply(arguments);
            }
        };
    }

    static McpServer server() {
        AgentPolicy policy = AgentPolicy.builder()
                .agent("a", Set.of("echo", "boom", "refuse", "fail"), List.of(), List.of("**"))
                .build();
        ToolRegistry registry = new ToolRegistry(policy);
        registry.register(tool("echo", ToolSpec.builder("echo").required("text", ToolSpec.ArgType.STRING).build(),
                args -> ToolResult.ok((String) args.get("text"))));
        registry.register(tool("boom", ToolSpec.builder("boom").build(), args -> {
            throw new IllegalStateException("kaboom");
        }));
        registry.register(tool("refuse", ToolSpec.builder("refuse").build(),
                args -> ToolResult.denied("agent 'a' may not write 'x'")));
        registry.register(tool("fail", ToolSpec.builder("fail").build(),
                args -> ToolResult.failed("disk exploded")));
        registry.register(tool("secret", ToolSpec.builder("secret").build(), args -> ToolResult.ok("secret")));
        return new McpServer(registry, "a");
    }

    static JsonObject call(String name, String argsJson) {
        String line = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/call\",\"params\":{\"name\":\""
                + name + "\",\"arguments\":" + argsJson + "}}";
        return JsonParser.parseString(server().handle(line)).getAsJsonObject();
    }

    static void assertErrorClass(JsonObject answer, String expected) {
        assertTrue(answer.has("result"), answer.toString());
        JsonObject result = answer.getAsJsonObject("result");
        assertTrue(result.get("isError").getAsBoolean(), answer.toString());
        assertTrue(result.has("content"), answer.toString());
        assertEquals(expected, result.getAsJsonObject("_meta").get("errorClass").getAsString(), answer.toString());
    }

    @Test
    void toolNotAllowedGivesDenied() {
        assertErrorClass(call("secret", "{}"), "DENIED");
    }

    @Test
    void toolReturningDeniedGivesDenied() {
        JsonObject answer = call("refuse", "{}");
        assertErrorClass(answer, "DENIED");
        String text = answer.getAsJsonObject("result").getAsJsonArray("content").get(0)
                .getAsJsonObject().get("text").getAsString();
        assertTrue(text.contains("may not write"), text);
    }

    @Test
    void toolReturningFailedGivesFailed() {
        assertErrorClass(call("fail", "{}"), "FAILED");
    }

    @Test
    void throwingToolGivesFailed() {
        assertErrorClass(call("boom", "{}"), "FAILED");
    }

    @Test
    void okResultHasNoMeta() {
        JsonObject answer = call("echo", "{\"text\":\"hi\"}");
        JsonObject result = answer.getAsJsonObject("result");
        assertFalse(result.get("isError").getAsBoolean());
        assertFalse(result.has("_meta"), answer.toString());
    }

    @Test
    void unknownToolAndBadArgsStillGiveInvalidParams() {
        JsonObject unknown = call("nope", "{}");
        assertFalse(unknown.has("result"), unknown.toString());
        assertEquals(McpServer.INVALID_PARAMS, unknown.getAsJsonObject("error").get("code").getAsInt());
        JsonObject bad = call("echo", "{\"wrong\":1}");
        assertFalse(bad.has("result"), bad.toString());
        assertEquals(McpServer.INVALID_PARAMS, bad.getAsJsonObject("error").get("code").getAsInt());
    }
}
