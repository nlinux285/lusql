package com.algebra.lusql.harness.mcp;

import com.algebra.lusql.harness.tools.AgentPolicy;
import com.algebra.lusql.harness.tools.Tool;
import com.algebra.lusql.harness.tools.ToolRegistry;
import com.algebra.lusql.harness.tools.ToolResult;
import com.algebra.lusql.harness.tools.ToolSpec;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class McpClientProtocolTest {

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
                .agent("a", Set.of("echo", "boom"), List.of(), List.of("**"))
                .build();
        ToolRegistry registry = new ToolRegistry(policy);
        registry.register(tool("echo", ToolSpec.builder("echo").required("text", ToolSpec.ArgType.STRING).build(),
                args -> ToolResult.ok((String) args.get("text"))));
        registry.register(tool("boom", ToolSpec.builder("boom").build(), args -> {
            throw new IllegalStateException("kaboom");
        }));
        registry.register(tool("secret", ToolSpec.builder("secret").build(), args -> ToolResult.ok("secret")));
        return new McpServer(registry, "a");
    }

    static McpClient client() {
        return new McpClient(new InProcessTransport(server()), 2000, 10_000);
    }

    @Test
    void initializeReturnsTrueAndSendsNotification() {
        InProcessTransport inner = new InProcessTransport(server());
        List<String> sent = new ArrayList<>();
        McpTransport recording = line -> {
            sent.add(line);
            return inner.exchange(line);
        };
        McpClient c = new McpClient(recording, 2000, 10_000);
        assertTrue(c.initialize());
        assertTrue(sent.stream().anyMatch(l -> l.contains("\"initialize\"")));
        assertTrue(sent.stream().anyMatch(l -> l.contains("notifications/initialized")));
    }

    @Test
    void listToolsReturnsOnlyAllowedTools() {
        McpClient c = client();
        c.initialize();
        List<String> tools = c.listTools();
        assertEquals(Set.of("echo", "boom"), Set.copyOf(tools));
        assertEquals(2, tools.size());
    }

    @Test
    void callRoundTrips() {
        ToolResult r = client().callTool("echo", Map.of("text", "hello"));
        assertTrue(r.isOk(), r.toString());
        assertEquals(McpResultGuard.clean("echo", "hello"), r.output());
    }

    @Test
    void deniedToolGivesDenied() {
        ToolResult r = client().callTool("secret", Map.of());
        assertFalse(r.isOk());
        assertEquals(ToolResult.ErrorClass.DENIED, r.error(), r.toString());
    }

    @Test
    void unknownToolAndBadArgsGiveInvalidArgs() {
        McpClient c = client();
        ToolResult unknown = c.callTool("nope", Map.of());
        assertEquals(ToolResult.ErrorClass.INVALID_ARGS, unknown.error(), unknown.toString());
        ToolResult bad = c.callTool("echo", Map.of("wrong", 1));
        assertEquals(ToolResult.ErrorClass.INVALID_ARGS, bad.error(), bad.toString());
    }

    @Test
    void throwingToolGivesFailed() {
        ToolResult r = client().callTool("boom", Map.of());
        assertEquals(ToolResult.ErrorClass.FAILED, r.error(), r.toString());
    }

    @Test
    void wrongIdGivesFailed() {
        McpTransport t = line -> "{\"jsonrpc\":\"2.0\",\"id\":99,\"result\":{\"content\":[{\"type\":\"text\",\"text\":\"x\"}],\"isError\":false}}";
        ToolResult r = new McpClient(t, 1000, 1000).callTool("echo", Map.of("text", "x"));
        assertEquals(ToolResult.ErrorClass.FAILED, r.error(), r.toString());
    }

    @Test
    void malformedAnswerGivesFailed() {
        McpClient c = new McpClient(line -> "this is not json {", 1000, 1000);
        ToolResult r = c.callTool("echo", Map.of("text", "x"));
        assertEquals(ToolResult.ErrorClass.FAILED, r.error(), r.toString());
        McpClient empty = new McpClient(line -> "{\"jsonrpc\":\"2.0\",\"id\":1}", 1000, 1000);
        assertEquals(ToolResult.ErrorClass.FAILED, empty.callTool("echo", Map.of()).error());
        assertFalse(c.initialize());
        assertNotNull(c.listTools());
        assertTrue(c.listTools().isEmpty());
    }

    @Test
    void throwingTransportGivesFailed() {
        McpClient c = new McpClient(line -> {
            throw new java.io.IOException("pipe broken");
        }, 1000, 1000);
        ToolResult r = c.callTool("echo", Map.of("text", "x"));
        assertEquals(ToolResult.ErrorClass.FAILED, r.error(), r.toString());
    }
}
