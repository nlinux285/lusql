package com.algebra.lusql.harness.tools;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Registry of tools and gateway for every tool call.
 * {@link #call} checks, in this order: the tool is registered (else UNKNOWN_TOOL),
 * the agent may use it (else DENIED), the arguments match the schema (else INVALID_ARGS),
 * then the tool runs (exceptions become FAILED). It never throws for bad input.
 */
public final class ToolRegistry {

    private final AgentPolicy policy;
    private final Map<String, Tool> tools = new LinkedHashMap<>();

    public ToolRegistry(AgentPolicy policy) {
        this.policy = Objects.requireNonNull(policy, "policy");
    }

    public AgentPolicy policy() {
        return policy;
    }

    /** Registers a tool. A tool name can be registered only once. */
    public synchronized ToolRegistry register(Tool tool) {
        Objects.requireNonNull(tool, "tool");
        ToolSpec spec = Objects.requireNonNull(tool.spec(), "tool.spec()");
        if (tools.containsKey(spec.name())) {
            throw new IllegalArgumentException("tool already registered: " + spec.name());
        }
        tools.put(spec.name(), tool);
        return this;
    }

    public synchronized boolean isRegistered(String toolName) {
        return toolName != null && tools.containsKey(toolName);
    }

    public synchronized Set<String> toolNames() {
        return Collections.unmodifiableSet(new java.util.LinkedHashSet<>(tools.keySet()));
    }

    public synchronized ToolSpec specOf(String toolName) {
        Tool t = toolName == null ? null : tools.get(toolName);
        return t == null ? null : t.spec();
    }

    /** Calls a tool for an agent. Never throws. */
    public ToolResult call(String agentName, String toolName, Map<String, Object> arguments) {
        try {
            Tool tool;
            synchronized (this) {
                tool = toolName == null ? null : tools.get(toolName);
            }
            if (tool == null) {
                return ToolResult.unknownTool("unknown tool: " + toolName);
            }
            if (!policy.mayUseTool(agentName, toolName)) {
                return ToolResult.denied("agent '" + agentName + "' may not use tool '" + toolName + "'");
            }
            Map<String, Object> args = arguments == null ? Map.of() : new LinkedHashMap<>(arguments);
            String problem = tool.spec().validate(args);
            if (problem != null) {
                return ToolResult.invalidArgs(problem);
            }
            ToolResult result = tool.run(agentName, Collections.unmodifiableMap(args));
            if (result == null) {
                return ToolResult.failed("tool '" + toolName + "' returned no result");
            }
            return result;
        } catch (Throwable t) {
            if (t instanceof VirtualMachineError vme && !(t instanceof StackOverflowError)) {
                throw vme;
            }
            String msg = t.getMessage();
            return ToolResult.failed("tool '" + toolName + "' failed: " + t.getClass().getSimpleName()
                    + (msg == null ? "" : ": " + msg));
        }
    }
}
