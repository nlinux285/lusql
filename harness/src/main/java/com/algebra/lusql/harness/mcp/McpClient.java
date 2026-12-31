package com.algebra.lusql.harness.mcp;

import com.algebra.lusql.harness.tools.ToolResult;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Small MCP client used by the controller. It sends JSON-RPC lines through an {@link McpTransport},
 * applies a timeout to every exchange, limits the size of answers and wraps tool text as DATA.
 * It never interprets or follows tool text and never throws for bad input from the transport or server.
 */
public final class McpClient {

    /** Answer lines longer than this are refused. */
    public static final int MAX_ANSWER_LINE_CHARS = 1_000_000;
    public static final String CUT_MARKER = "\n...[result cut by lusql-harness client: ";

    private static final Gson GSON = new GsonBuilder().serializeNulls().disableHtmlEscaping().create();
    private static final long JOIN_MARGIN_MILLIS = 100;

    private final McpTransport transport;
    private final long timeoutMillis;
    private final int maxResultChars;
    private long nextId = 1;

    public McpClient(McpTransport transport, long timeoutMillis, int maxResultChars) {
        this.transport = Objects.requireNonNull(transport, "transport");
        this.timeoutMillis = timeoutMillis <= 0 ? 1 : timeoutMillis;
        this.maxResultChars = Math.max(0, maxResultChars);
    }

    /** Thrown internally when an exchange does not give a usable answer. */
    private static final class ExchangeException extends Exception {
        ExchangeException(String message) {
            super(message);
        }
    }

    /** Sends initialize and then notifications/initialized. True when the server answered with a result. */
    public synchronized boolean initialize() {
        try {
            JsonObject params = new JsonObject();
            params.addProperty("protocolVersion", McpServer.PROTOCOL_VERSION);
            params.add("capabilities", new JsonObject());
            JsonObject info = new JsonObject();
            info.addProperty("name", "lusql-harness-client");
            info.addProperty("version", McpServer.SERVER_VERSION);
            params.add("clientInfo", info);
            JsonObject answer = request("initialize", params);
            if (answer == null || !answer.has("result") || !answer.get("result").isJsonObject()) {
                return false;
            }
            JsonObject note = new JsonObject();
            note.addProperty("jsonrpc", "2.0");
            note.addProperty("method", "notifications/initialized");
            try {
                exchangeWithTimeout(GSON.toJson(note));
            } catch (Exception ignored) {
                // A notification has no answer; problems sending it are not fatal here.
            }
            return true;
        } catch (Throwable t) {
            rethrowIfFatal(t);
            return false;
        }
    }

    /** Returns the names of the tools the server lists, or an empty list on any problem. */
    public synchronized List<String> listTools() {
        try {
            JsonObject answer = request("tools/list", new JsonObject());
            if (answer == null) {
                return Collections.emptyList();
            }
            JsonElement result = answer.get("result");
            if (result == null || !result.isJsonObject()) {
                return Collections.emptyList();
            }
            JsonElement tools = result.getAsJsonObject().get("tools");
            if (tools == null || !tools.isJsonArray()) {
                return Collections.emptyList();
            }
            List<String> names = new ArrayList<>();
            for (JsonElement t : tools.getAsJsonArray()) {
                if (t != null && t.isJsonObject()) {
                    JsonElement n = t.getAsJsonObject().get("name");
                    if (n != null && n.isJsonPrimitive() && n.getAsJsonPrimitive().isString()) {
                        names.add(n.getAsString());
                    }
                }
            }
            return Collections.unmodifiableList(names);
        } catch (Throwable t) {
            rethrowIfFatal(t);
            return Collections.emptyList();
        }
    }

    /** Calls a tool through the server and maps the answer to a {@link ToolResult}. */
    public synchronized ToolResult callTool(String name, Map<String, Object> arguments) {
        try {
            JsonObject params = new JsonObject();
            params.addProperty("name", name);
            Map<String, Object> args = arguments == null ? new LinkedHashMap<>() : arguments;
            params.add("arguments", GSON.toJsonTree(args));
            JsonObject answer;
            try {
                answer = request("tools/call", params);
            } catch (ExchangeException e) {
                return ToolResult.failed(e.getMessage());
            }
            JsonElement err = answer.get("error");
            if (err != null && !err.isJsonNull()) {
                if (!err.isJsonObject()) {
                    return ToolResult.failed("malformed answer from MCP server: error is not an object");
                }
                JsonObject e = err.getAsJsonObject();
                Integer code = null;
                JsonElement c = e.get("code");
                if (c != null && c.isJsonPrimitive() && c.getAsJsonPrimitive().isNumber()) {
                    try {
                        code = c.getAsInt();
                    } catch (RuntimeException ignored) {
                        code = null;
                    }
                }
                String message = "";
                JsonElement m = e.get("message");
                if (m != null && m.isJsonPrimitive()) {
                    message = stripControl(m.getAsString());
                }
                if (code != null && code == McpServer.INVALID_PARAMS) {
                    return ToolResult.invalidArgs(message);
                }
                return ToolResult.failed("MCP error " + (code == null ? "?" : code) + ": " + message);
            }
            JsonElement res = answer.get("result");
            if (res == null || !res.isJsonObject()) {
                return ToolResult.failed("malformed answer from MCP server: no result and no error");
            }
            JsonObject result = res.getAsJsonObject();
            String text = extractText(result);
            boolean isError = false;
            JsonElement ie = result.get("isError");
            if (ie != null && ie.isJsonPrimitive() && ie.getAsJsonPrimitive().isBoolean()) {
                isError = ie.getAsBoolean();
            } else if (ie != null && !ie.isJsonNull()) {
                return ToolResult.failed("malformed answer from MCP server: isError is not a boolean");
            }
            String cleaned = McpResultGuard.clean(name, cut(text));
            if (!isError) {
                return ToolResult.ok(cleaned);
            }
            String errorClass = metaErrorClass(result);
            if ("DENIED".equals(errorClass)) {
                return ToolResult.denied(cleaned);
            }
            if ("FAILED".equals(errorClass)) {
                return ToolResult.failed(cleaned);
            }
            if (saysDenied(text)) {
                return ToolResult.denied(cleaned);
            }
            return ToolResult.failed(cleaned);
        } catch (Throwable t) {
            rethrowIfFatal(t);
            return ToolResult.failed("MCP client problem: " + t.getClass().getSimpleName());
        }
    }

    // ---------------------------------------------------------------- internals

    /** Returns result._meta.errorClass when it is a string, otherwise null. Never throws. */
    private static String metaErrorClass(JsonObject result) {
        try {
            JsonElement meta = result.get("_meta");
            if (meta == null || !meta.isJsonObject()) {
                return null;
            }
            JsonElement ec = meta.getAsJsonObject().get("errorClass");
            if (ec == null || !ec.isJsonPrimitive() || !ec.getAsJsonPrimitive().isString()) {
                return null;
            }
            return ec.getAsString();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private JsonObject request(String method, JsonObject params) throws ExchangeException {
        long id = nextId++;
        JsonObject req = new JsonObject();
        req.addProperty("jsonrpc", "2.0");
        req.addProperty("id", id);
        req.addProperty("method", method);
        req.add("params", params);
        String line;
        try {
            line = exchangeWithTimeout(GSON.toJson(req));
        } catch (TimeoutException e) {
            throw new ExchangeException("timeout: no answer from MCP server within " + timeoutMillis + " ms");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ExchangeException("interrupted while waiting for the MCP server");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            throw new ExchangeException("transport failure: " + cause.getClass().getSimpleName()
                    + (cause.getMessage() == null ? "" : ": " + stripControl(cause.getMessage())));
        } catch (Exception e) {
            throw new ExchangeException("transport failure: " + e.getClass().getSimpleName());
        }
        if (line == null) {
            throw new ExchangeException("malformed answer from MCP server: no answer line");
        }
        if (line.length() > MAX_ANSWER_LINE_CHARS) {
            throw new ExchangeException("answer from MCP server refused: longer than "
                    + MAX_ANSWER_LINE_CHARS + " characters");
        }
        JsonElement parsed;
        try {
            parsed = JsonParser.parseString(line);
        } catch (RuntimeException e) {
            throw new ExchangeException("malformed answer from MCP server: not valid JSON");
        }
        if (parsed == null || !parsed.isJsonObject()) {
            throw new ExchangeException("malformed answer from MCP server: not a JSON object");
        }
        JsonObject answer = parsed.getAsJsonObject();
        JsonElement aid = answer.get("id");
        if (!idMatches(aid, id)) {
            throw new ExchangeException("malformed answer from MCP server: wrong id (expected " + id + ")");
        }
        boolean hasResult = answer.has("result") && !answer.get("result").isJsonNull();
        boolean hasError = answer.has("error") && !answer.get("error").isJsonNull();
        if (!hasResult && !hasError) {
            throw new ExchangeException("malformed answer from MCP server: no result and no error");
        }
        return answer;
    }

    private static boolean idMatches(JsonElement aid, long expected) {
        if (aid == null || !aid.isJsonPrimitive() || !aid.getAsJsonPrimitive().isNumber()) {
            return false;
        }
        try {
            return new java.math.BigDecimal(aid.getAsString())
                    .compareTo(java.math.BigDecimal.valueOf(expected)) == 0;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Runs one exchange on a worker thread; on timeout the worker is interrupted and the caller returns. */
    private String exchangeWithTimeout(String line) throws Exception {
        FutureTask<String> task = new FutureTask<>(() -> transport.exchange(line));
        Thread worker = new Thread(task, "mcp-client-exchange");
        worker.setDaemon(true);
        worker.start();
        try {
            return task.get(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            task.cancel(true);
            worker.interrupt();
            worker.join(JOIN_MARGIN_MILLIS);
            throw e;
        } catch (InterruptedException e) {
            task.cancel(true);
            worker.interrupt();
            throw e;
        }
    }

    private static String extractText(JsonObject result) {
        JsonElement content = result.get("content");
        if (content == null || !content.isJsonArray()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        JsonArray arr = content.getAsJsonArray();
        for (JsonElement item : arr) {
            if (item != null && item.isJsonObject()) {
                JsonElement t = item.getAsJsonObject().get("text");
                if (t != null && t.isJsonPrimitive()) {
                    if (sb.length() > 0) {
                        sb.append('\n');
                    }
                    sb.append(t.getAsString());
                }
            }
        }
        return sb.toString();
    }

    /** Cuts the tool text at maxResultChars and appends a clear marker. */
    private String cut(String text) {
        String s = text == null ? "" : text;
        if (s.length() <= maxResultChars) {
            return s;
        }
        int at = maxResultChars;
        if (at > 0 && Character.isHighSurrogate(s.charAt(at - 1))) {
            at--;
        }
        return s.substring(0, at) + CUT_MARKER + at + " of " + s.length() + " characters shown]";
    }

    private static boolean saysDenied(String text) {
        if (text == null) {
            return false;
        }
        String t = text.toLowerCase(Locale.ROOT);
        return t.contains("may not use") || t.contains("may not be used") || t.contains("not allowed")
                || t.contains("denied") || t.contains("not permitted");
    }

    private static String stripControl(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '\n' || ch == '\t' || !Character.isISOControl(ch)) {
                sb.append(ch);
            }
        }
        return sb.toString();
    }

    private static void rethrowIfFatal(Throwable t) {
        if (t instanceof VirtualMachineError vme && !(t instanceof StackOverflowError)) {
            throw vme;
        }
    }
}
