package com.algebra.lusql.harness.mcp;

import com.algebra.lusql.harness.tools.ToolSpec;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * Turns a {@link ToolSpec} into a small JSON-Schema-like object usable as an MCP inputSchema:
 * {"type":"object","properties":{...},"required":[...]}.
 */
public final class McpSchema {

    private McpSchema() {
    }

    /** Builds the inputSchema object of a tool spec. */
    public static JsonObject inputSchema(ToolSpec spec) {
        JsonObject schema = new JsonObject();
        schema.addProperty("type", "object");
        JsonObject properties = new JsonObject();
        JsonArray required = new JsonArray();
        if (spec != null) {
            for (ToolSpec.ArgSpec arg : spec.args()) {
                JsonObject prop = new JsonObject();
                prop.addProperty("type", jsonType(arg.type()));
                properties.add(arg.name(), prop);
                if (arg.required()) {
                    required.add(arg.name());
                }
            }
        }
        schema.add("properties", properties);
        schema.add("required", required);
        return schema;
    }

    /** JSON-Schema type name of an argument type. */
    public static String jsonType(ToolSpec.ArgType type) {
        return switch (type) {
            case STRING -> "string";
            case INTEGER -> "integer";
            case BOOLEAN -> "boolean";
        };
    }
}
