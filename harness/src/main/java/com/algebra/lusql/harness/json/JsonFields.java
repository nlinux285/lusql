package com.algebra.lusql.harness.json;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Strict reading of a JSON object. Every field must be asked for by name, has to be present and
 * of the right type, and {@link #finish()} rejects any field nobody asked for (so a typo such as
 * "testCommnd" is an error, not silently ignored). Errors are reported with the exception type of
 * the caller, passed in as {@code fail}.
 */
public final class JsonFields {

    private final JsonObject object;
    private final String what;
    private final Function<String, ? extends RuntimeException> fail;
    private final Set<String> read = new HashSet<>();

    private JsonFields(JsonObject object, String what, Function<String, ? extends RuntimeException> fail) {
        this.object = object;
        this.what = what;
        this.fail = fail;
    }

    /** Parses {@code text}, which must be one JSON object. {@code what} names it in error messages. */
    public static JsonFields parse(String text, String what, Function<String, ? extends RuntimeException> fail) {
        JsonElement root;
        try {
            root = JsonParser.parseString(text);
        } catch (JsonParseException e) {
            throw fail.apply(what + " is not valid JSON: " + e.getMessage());
        }
        if (!root.isJsonObject()) {
            throw fail.apply(what + " must be one JSON object");
        }
        return new JsonFields(root.getAsJsonObject(), what, fail);
    }

    /** Pretty-printed JSON text with a final line ending. Null values are kept, not dropped. */
    public static String pretty(JsonObject object) {
        return new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().serializeNulls().create().toJson(object)
                + "\n";
    }

    public String string(String key) {
        JsonElement element = required(key);
        if (!isString(element)) {
            throw wrongType(key, "a string");
        }
        return element.getAsString();
    }

    /** A string, or null when the JSON value is null. */
    public String nullableString(String key) {
        JsonElement element = required(key);
        if (element.isJsonNull()) {
            return null;
        }
        if (!isString(element)) {
            throw wrongType(key, "a string or null");
        }
        return element.getAsString();
    }

    public int integer(String key) {
        JsonElement element = required(key);
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw wrongType(key, "a whole number");
        }
        BigDecimal number = element.getAsBigDecimal();
        try {
            return number.intValueExact();
        } catch (ArithmeticException e) {
            throw wrongType(key, "a whole number that fits in an int");
        }
    }

    /** A number that may have decimals, such as a cost in dollars. */
    public double decimal(String key) {
        JsonElement element = required(key);
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
            throw wrongType(key, "a number");
        }
        return element.getAsDouble();
    }

    public List<String> stringList(String key) {
        JsonElement element = required(key);
        if (!element.isJsonArray()) {
            throw wrongType(key, "a list of strings");
        }
        JsonArray array = element.getAsJsonArray();
        List<String> values = new ArrayList<>();
        for (JsonElement item : array) {
            if (!isString(item)) {
                throw wrongType(key, "a list of strings");
            }
            values.add(item.getAsString());
        }
        return values;
    }

    public Map<String, String> stringMap(String key) {
        JsonElement element = required(key);
        if (!element.isJsonObject()) {
            throw wrongType(key, "an object whose values are strings");
        }
        Map<String, String> values = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
            if (!isString(entry.getValue())) {
                throw wrongType(key, "an object whose values are strings");
            }
            values.put(entry.getKey(), entry.getValue().getAsString());
        }
        return values;
    }

    /** Call after reading all fields: fails if the JSON holds any field that was not asked for. */
    public void finish() {
        for (String key : object.keySet()) {
            if (!read.contains(key)) {
                throw fail.apply(what + ": unknown field '" + key + "'");
            }
        }
    }

    private JsonElement required(String key) {
        read.add(key);
        JsonElement element = object.get(key);
        if (element == null) {
            throw fail.apply(what + ": missing field '" + key + "'");
        }
        return element;
    }

    private static boolean isString(JsonElement element) {
        return element.isJsonPrimitive() && element.getAsJsonPrimitive().isString();
    }

    private RuntimeException wrongType(String key, String expected) {
        return fail.apply(what + ": field '" + key + "' must be " + expected);
    }
}
