package com.algebra.lusql.harness.mcp;

import com.algebra.lusql.harness.tools.ToolRegistry;
import com.algebra.lusql.harness.tools.ToolResult;
import com.algebra.lusql.harness.tools.ToolSpec;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Narrow MCP server (JSON-RPC 2.0) in front of a {@link ToolRegistry}.
 * It has no tools of its own: tools/list shows the registry tools the agent may use and
 * tools/call hands every call to {@link ToolRegistry#call}. One server serves one agent.
 */
public final class McpServer {

    public static final String SERVER_NAME = "lusql-harness";
    public static final String SERVER_VERSION = "0.1.0";
    public static final String PROTOCOL_VERSION = "2024-11-05";

    public static final int PARSE_ERROR = -32700;
    public static final int INVALID_REQUEST = -32600;
    public static final int METHOD_NOT_FOUND = -32601;
    public static final int INVALID_PARAMS = -32602;
    public static final int INTERNAL_ERROR = -32603;

    /** Maximum number of characters of tool output sent back. */
    public static final int MAX_OUTPUT_CHARS = 64 * 1024;
    public static final String TRUNCATION_MARKER = "\n...[output truncated by lusql-harness: ";

    private static final Gson GSON = new GsonBuilder().serializeNulls().disableHtmlEscaping().create();

    private final ToolRegistry registry;
    private final String agentName;

    public McpServer(ToolRegistry registry, String agentName) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.agentName = agentName;
    }

    public String agentName() {
        return agentName;
    }

    /** Handles one JSON-RPC line. Returns the answer as one line of JSON, or null for a notification. Never throws. */
    public String handle(String jsonLine) {
        JsonElement id = JsonNull.INSTANCE;
        boolean notification = false;
        try {
            JsonElement parsed;
            try {
                parsed = JsonParser.parseString(jsonLine == null ? "" : jsonLine);
            } catch (RuntimeException e) {
                return error(JsonNull.INSTANCE, PARSE_ERROR, "parse error");
            }
            if (parsed == null || !parsed.isJsonObject()) {
                return error(JsonNull.INSTANCE, INVALID_REQUEST, "invalid request: not a JSON object");
            }
            JsonObject req = parsed.getAsJsonObject();
            if (req.has("id")) {
                JsonElement rawId = req.get("id");
                if (rawId.isJsonNull() || (rawId.isJsonPrimitive()
                        && (rawId.getAsJsonPrimitive().isString() || rawId.getAsJsonPrimitive().isNumber()))) {
                    id = rawId;
                } else {
                    return error(JsonNull.INSTANCE, INVALID_REQUEST, "invalid request: id must be a string, number or null");
                }
            } else {
                notification = true;
            }
            JsonElement version = req.get("jsonrpc");
            if (version == null || !version.isJsonPrimitive() || !version.getAsJsonPrimitive().isString()
                    || !"2.0".equals(version.getAsString())) {
                return error(id, INVALID_REQUEST, "invalid request: jsonrpc must be \"2.0\"");
            }
            JsonElement methodEl = req.get("method");
            if (methodEl == null || !methodEl.isJsonPrimitive() || !methodEl.getAsJsonPrimitive().isString()) {
                return error(id, INVALID_REQUEST, "invalid request: method missing or not a string");
            }
            String method = methodEl.getAsString();
            JsonElement params = req.get("params");
            if (params != null && !params.isJsonNull() && !params.isJsonObject() && !params.isJsonArray()) {
                return notification ? null : error(id, INVALID_REQUEST, "invalid request: params must be an object or array");
            }

            if (notification) {
                // Notifications never get an answer (notifications/initialized and any other).
                return null;
            }

            return switch (method) {
                case "initialize" -> result(id, initializeResult());
                case "ping" -> result(id, new JsonObject());
                case "tools/list" -> result(id, toolsList());
                case "tools/call" -> toolsCall(id, params);
                default -> error(id, METHOD_NOT_FOUND, "method not found: " + method);
            };
        } catch (Throwable t) {
            if (t instanceof VirtualMachineError vme && !(t instanceof StackOverflowError)) {
                throw vme;
            }
            if (notification) {
                return null;
            }
            try {
                return error(id, INTERNAL_ERROR, "internal error: " + t.getClass().getSimpleName());
            } catch (Throwable t2) {
                return "{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":-32603,\"message\":\"internal error\"}}";
            }
        }
    }

    private JsonObject initializeResult() {
        JsonObject result = new JsonObject();
        result.addProperty("protocolVersion", PROTOCOL_VERSION);
        JsonObject tools = new JsonObject();
        tools.addProperty("listChanged", false);
        JsonObject caps = new JsonObject();
        caps.add("tools", tools);
        result.add("capabilities", caps);
        JsonObject info = new JsonObject();
        info.addProperty("name", SERVER_NAME);
        info.addProperty("version", SERVER_VERSION);
        result.add("serverInfo", info);
        return result;
    }

    private JsonObject toolsList() {
        JsonArray list = new JsonArray();
        for (String name : registry.toolNames()) {
            if (!registry.policy().mayUseTool(agentName, name)) {
                continue;
            }
            ToolSpec spec = registry.specOf(name);
            if (spec == null) {
                continue;
            }
            JsonObject tool = new JsonObject();
            tool.addProperty("name", name);
            tool.addProperty("description", name);
            tool.add("inputSchema", McpSchema.inputSchema(spec));
            list.add(tool);
        }
        JsonObject result = new JsonObject();
        result.add("tools", list);
        return result;
    }

    private String toolsCall(JsonElement id, JsonElement params) {
        if (params == null || !params.isJsonObject()) {
            return error(id, INVALID_PARAMS, "invalid params: params must be an object with a tool name");
        }
        JsonObject p = params.getAsJsonObject();
        JsonElement nameEl = p.get("name");
        if (nameEl == null || !nameEl.isJsonPrimitive() || !nameEl.getAsJsonPrimitive().isString()) {
            return error(id, INVALID_PARAMS, "invalid params: name missing or not a string");
        }
        String name = nameEl.getAsString();
        JsonElement argsEl = p.get("arguments");
        Map<String, Object> args;
        if (argsEl == null || argsEl.isJsonNull()) {
            args = new LinkedHashMap<>();
        } else if (argsEl.isJsonObject()) {
            args = toMap(argsEl.getAsJsonObject());
        } else {
            return error(id, INVALID_PARAMS, "invalid params: arguments must be an object");
        }

        ToolResult r = registry.call(agentName, name, args);
        if (r == null) {
            return error(id, INTERNAL_ERROR, "internal error: no tool result");
        }
        if (r.isOk()) {
            return result(id, callResult(r.output(), false));
        }
        return switch (r.error()) {
            case UNKNOWN_TOOL, INVALID_ARGS -> error(id, INVALID_PARAMS, r.output());
            case DENIED, FAILED -> result(id, withErrorClass(callResult(r.output(), true), r.error().name()));
            default -> error(id, INTERNAL_ERROR, "internal error: unexpected tool result");
        };
    }

    private static JsonObject withErrorClass(JsonObject result, String errorClass) {
        JsonObject meta = new JsonObject();
        meta.addProperty("errorClass", errorClass);
        result.add("_meta", meta);
        return result;
    }

    private static JsonObject callResult(String text, boolean isError) {
        JsonObject item = new JsonObject();
        item.addProperty("type", "text");
        item.addProperty("text", truncate(text));
        JsonArray content = new JsonArray();
        content.add(item);
        JsonObject result = new JsonObject();
        result.add("content", content);
        result.addProperty("isError", isError);
        return result;
    }

    /** Cuts text longer than {@link #MAX_OUTPUT_CHARS} and appends a clear marker. */
    static String truncate(String text) {
        String s = text == null ? "" : text;
        if (s.length() <= MAX_OUTPUT_CHARS) {
            return s;
        }
        int cut = MAX_OUTPUT_CHARS;
        if (Character.isHighSurrogate(s.charAt(cut - 1))) {
            cut--;
        }
        return s.substring(0, cut) + TRUNCATION_MARKER + cut + " of " + s.length() + " characters shown]";
    }

    private static Map<String, Object> toMap(JsonObject obj) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
            map.put(e.getKey(), toJava(e.getValue()));
        }
        return map;
    }

    private static Object toJava(JsonElement el) {
        if (el == null || el.isJsonNull()) {
            return null;
        }
        if (el.isJsonObject()) {
            return toMap(el.getAsJsonObject());
        }
        if (el.isJsonArray()) {
            List<Object> list = new ArrayList<>();
            for (JsonElement item : el.getAsJsonArray()) {
                list.add(toJava(item));
            }
            return list;
        }
        JsonPrimitive p = el.getAsJsonPrimitive();
        if (p.isBoolean()) {
            return p.getAsBoolean();
        }
        if (p.isNumber()) {
            try {
                BigDecimal bd = new BigDecimal(p.getAsString());
                try {
                    return bd.longValueExact();
                } catch (ArithmeticException notWhole) {
                    return bd.doubleValue();
                }
            } catch (NumberFormatException nfe) {
                return p.getAsDouble();
            }
        }
        return p.getAsString();
    }

    private static String result(JsonElement id, JsonObject result) {
        JsonObject resp = new JsonObject();
        resp.addProperty("jsonrpc", "2.0");
        resp.add("id", id == null ? JsonNull.INSTANCE : id);
        resp.add("result", result);
        return GSON.toJson(resp);
    }

    private static String error(JsonElement id, int code, String message) {
        JsonObject err = new JsonObject();
        err.addProperty("code", code);
        err.addProperty("message", message == null ? "" : message);
        JsonObject resp = new JsonObject();
        resp.addProperty("jsonrpc", "2.0");
        resp.add("id", id == null ? JsonNull.INSTANCE : id);
        resp.add("error", err);
        return GSON.toJson(resp);
    }
}
