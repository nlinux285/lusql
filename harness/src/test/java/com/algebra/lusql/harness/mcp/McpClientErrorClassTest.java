package com.algebra.lusql.harness.mcp;

import com.algebra.lusql.harness.tools.AgentPolicy;
import com.algebra.lusql.harness.tools.Tool;
import com.algebra.lusql.harness.tools.ToolRegistry;
import com.algebra.lusql.harness.tools.ToolResult;
import com.algebra.lusql.harness.tools.ToolSpec;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class McpClientErrorClassTest {

    private static McpTransport answering(String resultJson) {
        return line -> "{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":" + resultJson + "}";
    }

    private static String errorResult(String text, String metaJson) {
        String base = "{\"content\":[{\"type\":\"text\",\"text\":\"" + text + "\"}],\"isError\":true";
        if (metaJson != null) {
            base += ",\"_meta\":" + metaJson;
        }
        return base + "}";
    }

    private static ToolResult call(String resultJson) {
        return new McpClient(answering(resultJson), 2000, 10_000).callTool("t", Map.of());
    }

    @Test
    void errorClassDeniedWithoutTriggerWordsGivesDenied() {
        ToolResult r = call(errorResult("agent 'a' may not write 'x'", "{\"errorClass\":\"DENIED\"}"));
        assertFalse(r.isOk());
        assertEquals(ToolResult.ErrorClass.DENIED, r.error(), r.toString());
        assertEquals(McpResultGuard.clean("t", "agent 'a' may not write 'x'"), r.output());
    }

    @Test
    void errorClassFailedWithDeniedWordGivesFailed() {
        ToolResult r = call(errorResult("access denied by the database", "{\"errorClass\":\"FAILED\"}"));
        assertEquals(ToolResult.ErrorClass.FAILED, r.error(), r.toString());
        assertEquals(McpResultGuard.clean("t", "access denied by the database"), r.output());
    }

    @Test
    void noMetaFallsBackToTextRuleForDenied() {
        ToolResult r = call(errorResult("agent a may not use tool t", null));
        assertEquals(ToolResult.ErrorClass.DENIED, r.error(), r.toString());
    }

    @Test
    void noMetaPlainFailureGivesFailed() {
        ToolResult r = call(errorResult("something broke", null));
        assertEquals(ToolResult.ErrorClass.FAILED, r.error(), r.toString());
    }

    @Test
    void metaWithoutErrorClassFallsBack() {
        ToolResult d = call(errorResult("agent a may not use tool t", "{}"));
        assertEquals(ToolResult.ErrorClass.DENIED, d.error(), d.toString());
        ToolResult f = call(errorResult("something broke", "{\"other\":1}"));
        assertEquals(ToolResult.ErrorClass.FAILED, f.error(), f.toString());
    }

    @Test
    void numericErrorClassFallsBack() {
        ToolResult d = call(errorResult("agent a may not use tool t", "{\"errorClass\":7}"));
        assertNotNull(d);
        assertEquals(ToolResult.ErrorClass.DENIED, d.error(), d.toString());
        ToolResult f = call(errorResult("something broke", "{\"errorClass\":7}"));
        assertEquals(ToolResult.ErrorClass.FAILED, f.error(), f.toString());
    }

    @Test
    void unknownStringErrorClassFallsBack() {
        ToolResult d = call(errorResult("agent a may not use tool t", "{\"errorClass\":\"weird\"}"));
        assertEquals(ToolResult.ErrorClass.DENIED, d.error(), d.toString());
        ToolResult f = call(errorResult("something broke", "{\"errorClass\":\"denied\"}"));
        assertEquals(ToolResult.ErrorClass.FAILED, f.error(), f.toString());
    }

    @Test
    void oddMetaTypesNeverThrow() {
        ToolResult a = call(errorResult("something broke", "\"text\""));
        assertEquals(ToolResult.ErrorClass.FAILED, a.error(), a.toString());
        ToolResult b = call(errorResult("something broke", "[1,2]"));
        assertEquals(ToolResult.ErrorClass.FAILED, b.error(), b.toString());
        ToolResult c = call(errorResult("something broke", "null"));
        assertEquals(ToolResult.ErrorClass.FAILED, c.error(), c.toString());
        ToolResult d = call(errorResult("something broke", "{\"errorClass\":{\"x\":1}}"));
        assertEquals(ToolResult.ErrorClass.FAILED, d.error(), d.toString());
        ToolResult e = call(errorResult("something broke", "{\"errorClass\":null}"));
        assertEquals(ToolResult.ErrorClass.FAILED, e.error(), e.toString());
    }

    @Test
    void endToEndPolicyRefusalIsDenied() {
        AgentPolicy policy = AgentPolicy.builder()
                .agent("a", Set.of("writer"), List.of(), List.of("**"))
                .build();
        ToolRegistry registry = new ToolRegistry(policy);
        registry.register(new Tool() {
            @Override
            public ToolSpec spec() {
                return ToolSpec.builder("writer").build();
            }

            @Override
            public ToolResult run(String agentName, Map<String, Object> arguments) {
                return ToolResult.denied("agent 'a' may not write 'x'");
            }
        });
        McpClient client = new McpClient(new InProcessTransport(new McpServer(registry, "a")), 2000, 10_000);
        ToolResult r = client.callTool("writer", Map.of());
        assertFalse(r.isOk());
        assertEquals(ToolResult.ErrorClass.DENIED, r.error(), r.toString());
    }
}
