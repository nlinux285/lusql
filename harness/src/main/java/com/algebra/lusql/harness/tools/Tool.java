package com.algebra.lusql.harness.tools;

import java.util.Map;

/**
 * A registered tool: its spec (name and argument schema) and the code that runs it.
 * The registry validates the arguments against the spec before {@link #run} is called,
 * so implementations may rely on required arguments being present and correctly typed.
 */
public interface Tool {

    /** Name and argument schema of this tool. */
    ToolSpec spec();

    /**
     * Runs the tool.
     *
     * @param agentName the agent that called the tool (already allowed by the policy)
     * @param arguments arguments that match {@link #spec()}
     * @return the structured result; exceptions are turned into FAILED by the registry
     */
    ToolResult run(String agentName, Map<String, Object> arguments) throws Exception;
}
