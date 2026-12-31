package com.algebra.lusql.harness.tools;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Name of a tool and the schema of its arguments.
 */
public final class ToolSpec {

    /** Allowed argument types. */
    public enum ArgType {
        STRING,
        INTEGER,
        BOOLEAN
    }

    /** One argument of a tool: name, type and whether it is required. */
    public record ArgSpec(String name, ArgType type, boolean required) {
        public ArgSpec {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(type, "type");
            if (name.isBlank()) {
                throw new IllegalArgumentException("argument name must not be blank");
            }
        }
    }

    private final String name;
    private final Map<String, ArgSpec> args;

    private ToolSpec(String name, Map<String, ArgSpec> args) {
        this.name = name;
        this.args = Collections.unmodifiableMap(args);
    }

    public static Builder builder(String name) {
        return new Builder(name);
    }

    public String name() {
        return name;
    }

    /** Arguments in declaration order. */
    public List<ArgSpec> args() {
        return List.copyOf(args.values());
    }

    public ArgSpec arg(String argName) {
        return args.get(argName);
    }

    /**
     * Checks the given arguments against this schema.
     *
     * @return null when the arguments are valid, otherwise a description of the first problem
     */
    public String validate(Map<String, Object> arguments) {
        Map<String, Object> given = arguments == null ? Map.of() : arguments;
        List<String> problems = new ArrayList<>();
        for (String key : given.keySet()) {
            if (key == null || !args.containsKey(key)) {
                problems.add("unexpected argument '" + key + "'");
            }
        }
        for (ArgSpec spec : args.values()) {
            boolean present = given.containsKey(spec.name()) && given.get(spec.name()) != null;
            if (!present) {
                if (spec.required()) {
                    problems.add("missing required argument '" + spec.name() + "'");
                }
                continue;
            }
            Object value = given.get(spec.name());
            if (!matches(spec.type(), value)) {
                problems.add("argument '" + spec.name() + "' must be " + spec.type()
                        + " but was " + value.getClass().getSimpleName());
            }
        }
        return problems.isEmpty() ? null : String.join("; ", problems);
    }

    private static boolean matches(ArgType type, Object value) {
        return switch (type) {
            case STRING -> value instanceof String;
            case BOOLEAN -> value instanceof Boolean;
            case INTEGER -> isInteger(value);
        };
    }

    /** Accepts Integer and Long, and whole-number Doubles (Gson parses JSON numbers as Double). */
    static boolean isInteger(Object value) {
        if (value instanceof Integer || value instanceof Long || value instanceof Short || value instanceof Byte) {
            return true;
        }
        if (value instanceof Double d) {
            return !d.isNaN() && !d.isInfinite() && d == Math.rint(d) && Math.abs(d) <= 9.007199254740992E15;
        }
        if (value instanceof Float f) {
            return !f.isNaN() && !f.isInfinite() && f == Math.rint(f);
        }
        return false;
    }

    /** Builder for a tool spec. */
    public static final class Builder {
        private final String name;
        private final Map<String, ArgSpec> args = new LinkedHashMap<>();

        private Builder(String name) {
            Objects.requireNonNull(name, "name");
            if (name.isBlank()) {
                throw new IllegalArgumentException("tool name must not be blank");
            }
            this.name = name;
        }

        public Builder required(String argName, ArgType type) {
            return add(new ArgSpec(argName, type, true));
        }

        public Builder optional(String argName, ArgType type) {
            return add(new ArgSpec(argName, type, false));
        }

        private Builder add(ArgSpec spec) {
            if (args.containsKey(spec.name())) {
                throw new IllegalArgumentException("duplicate argument '" + spec.name() + "'");
            }
            args.put(spec.name(), spec);
            return this;
        }

        public ToolSpec build() {
            return new ToolSpec(name, new LinkedHashMap<>(args));
        }
    }

    @Override
    public String toString() {
        return "ToolSpec{name='" + name + "', args=" + args.values() + "}";
    }
}
