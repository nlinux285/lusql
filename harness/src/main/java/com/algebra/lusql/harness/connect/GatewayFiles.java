package com.algebra.lusql.harness.connect;

import com.algebra.lusql.harness.contract.StageContract;
import com.algebra.lusql.harness.mcp.InProcessTransport;
import com.algebra.lusql.harness.mcp.McpClient;
import com.algebra.lusql.harness.mcp.McpServer;
import com.algebra.lusql.harness.policy.ApprovalFlow;
import com.algebra.lusql.harness.policy.PolicyEngine;
import com.algebra.lusql.harness.policy.ProposedAction;
import com.algebra.lusql.harness.runtime.ActionException;
import com.algebra.lusql.harness.runtime.FileAccess;
import com.algebra.lusql.harness.tools.AgentPolicy;
import com.algebra.lusql.harness.tools.EditFileTool;
import com.algebra.lusql.harness.tools.PathGuard;
import com.algebra.lusql.harness.tools.ProcessRunner;
import com.algebra.lusql.harness.tools.StandardTools;
import com.algebra.lusql.harness.tools.ToolRegistry;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * The loop's file hands routed through the gateway: McpClient -> McpServer -> ToolRegistry.
 * Only read_file, write_file and edit_file are registered (least privilege). Denied or invalid requests throw
 * {@link ActionException}, exactly like {@code ProjectFiles}; a normal failure is reported as text.
 * Every read and write is first checked by the policy layer; during an automatic run nobody can be
 * asked, so anything that needs approval is refused (the safe default).
 */
public final class GatewayFiles implements FileAccess {

    private final McpClient client;
    private final ApprovalFlow flow;

    public GatewayFiles(McpClient client) {
        this.client = Objects.requireNonNull(client, "client");
        this.flow = new ApprovalFlow(new PolicyEngine(), (action, actionClass) -> ApprovalFlow.Answer.DENIED, 1000);
    }

    /** Builds the whole route for a Stage contract. */
    public static GatewayFiles forContract(Path root, StageContract contract, Set<String> tools) {
        return forPatterns(root, contract.agent(), contract.allowedFiles(), tools);
    }

    /** Builds the whole route for a Stage contract with all three file tools. */
    public static GatewayFiles forContract(Path root, StageContract contract) {
        return forPatterns(root, contract.agent(), contract.allowedFiles());
    }

    /** Builds the whole route for an agent name and its writable patterns. */
    public static GatewayFiles forPatterns(Path root, String agentName, List<String> writablePatterns) {
        return forPatterns(root, agentName, writablePatterns, Set.of("read_file", "write_file", "edit_file"));
    }

    /** The same route with only the named tools registered. */
    public static GatewayFiles forPatterns(Path root, String agentName, List<String> writablePatterns, Set<String> toolNames) {
        McpClient client;
        boolean ready;
        try {
            PathGuard guard = new PathGuard(root);
            AgentPolicy policy = AgentPolicy.builder()
                    .agent(agentName, toolNames, writablePatterns, List.of())
                    .build();
            StandardTools tools = new StandardTools(guard, policy, ProcessRunner.system(),
                    StandardTools.defaultGradleTestCommand(), Map.of(), 60);
            ToolRegistry registry = new ToolRegistry(policy);
            if (toolNames.contains("read_file")) {
                registry.register(tools.readFile());
            }
            if (toolNames.contains("write_file")) {
                registry.register(tools.writeFile());
            }
            if (toolNames.contains("edit_file")) {
                registry.register(new EditFileTool(guard, policy));
            }
            McpServer server = new McpServer(registry, agentName);
            InProcessTransport transport = new InProcessTransport(server);
            client = new McpClient(transport, 30000, 100000);
            ready = client.initialize();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("the gateway could not be built: " + e.getMessage(), e);
        }
        if (!ready) {
            throw new IllegalStateException("the gateway did not initialize");
        }
        return new GatewayFiles(client);
    }

    /** Refuses anything that is not a plain relative path with '/' separators. */
    private static void checkPlainPath(String path) throws IOException {
        boolean plain = path != null && !path.isBlank() && path.length() <= 260
                && path.indexOf('\0') < 0 && path.indexOf('\\') < 0 && path.indexOf(':') < 0
                && !path.startsWith("/");
        if (plain) {
            for (String part : path.split("/", -1)) {
                if (part.isEmpty() || part.equals(".") || part.equals("..")) {
                    plain = false;
                    break;
                }
            }
        }
        if (!plain) {
            throw new ActionException("the path '" + path + "' is not a plain relative path with '/' separators");
        }
    }

    @Override
    public String read(String path) throws IOException {
        checkPlainPath(path);
        var decision = flow.decide(new ProposedAction(ProposedAction.Kind.READ_FILE, path));
        if (!decision.allowed()) {
            throw new ActionException("the policy refuses to read '" + path + "': " + decision.reason());
        }
        var result = client.callTool("read_file", Map.of("path", path == null ? "" : path));
        if (result.isOk()) {
            return result.output();
        }
        String kind = String.valueOf(result.error());
        if (kind.equals("DENIED") || kind.equals("INVALID_ARGS") || kind.equals("UNKNOWN_TOOL")) {
            throw new ActionException("reading '" + path + "' is forbidden: " + result.output());
        }
        return "error: " + result.output();
    }

    @Override
    public String write(String path, String content) throws IOException {
        checkPlainPath(path);
        var decision = flow.decide(new ProposedAction(ProposedAction.Kind.WRITE_FILE, path));
        if (!decision.allowed()) {
            throw new ActionException("the policy refuses to write '" + path + "': " + decision.reason());
        }
        var result = client.callTool("write_file", Map.of("path", path == null ? "" : path,
                "content", content == null ? "" : content));
        if (result.isOk()) {
            return result.output();
        }
        String kind = String.valueOf(result.error());
        if (kind.equals("DENIED") || kind.equals("INVALID_ARGS") || kind.equals("UNKNOWN_TOOL")) {
            throw new ActionException("writing '" + path + "' is forbidden: " + result.output());
        }
        throw new IOException(result.output());
    }

    @Override
    public void checkRunTest(String command) throws IOException {
        var decision = flow.decide(new ProposedAction(ProposedAction.Kind.RUN_TEST, null));
        if (!decision.allowed()) {
            throw new ActionException("the policy refuses to run the tests: " + decision.reason());
        }
    }

    @Override
    public String edit(String path, String oldText, String newText) throws IOException {
        checkPlainPath(path);
        var decision = flow.decide(new ProposedAction(ProposedAction.Kind.WRITE_FILE, path));
        if (!decision.allowed()) {
            throw new ActionException("the policy refuses to edit '" + path + "': " + decision.reason());
        }
        var result = client.callTool("edit_file", Map.of("path", path,
                "old_text", oldText == null ? "" : oldText,
                "new_text", newText == null ? "" : newText));
        if (result.isOk()) {
            return result.output();
        }
        String kind = String.valueOf(result.error());
        if (kind.equals("DENIED") || kind.equals("INVALID_ARGS") || kind.equals("UNKNOWN_TOOL")) {
            throw new ActionException("editing '" + path + "' is forbidden: " + result.output());
        }
        return "error: " + result.output();
    }

    @Override
    public boolean exists(String path) {
        try {
            checkPlainPath(path);
        } catch (Exception e) {
            return false;
        }
        try {
            if (!flow.decide(new ProposedAction(ProposedAction.Kind.READ_FILE, path)).allowed()) {
                return false;
            }
            var result = client.callTool("read_file", Map.of("path", path == null ? "" : path));
            return result.isOk();
        } catch (RuntimeException e) {
            return false;
        }
    }
}
