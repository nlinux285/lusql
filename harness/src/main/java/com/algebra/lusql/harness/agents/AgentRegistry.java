package com.algebra.lusql.harness.agents;

import com.algebra.lusql.harness.approval.StartRefusedException;
import com.algebra.lusql.harness.contract.ModelTier;
import com.algebra.lusql.harness.contract.StageContract;
import com.algebra.lusql.harness.tools.AgentPolicy;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The registry of the writing specialist agents, read from harness/agents.json.
 * It checks that a Stage contract names a known agent, stays inside the folders
 * that agent may write and asks for a model tier at least as strong as the
 * agent's minimum tier. It also tells the file gateway which tools the agent gets.
 */
public final class AgentRegistry {

    /** The three file tools offered when no agent file applies. */
    public static final Set<String> DEFAULT_TOOLS = Set.of("read_file", "write_file", "edit_file");

    /** The relative location of the agent file inside a project folder. */
    private static final String FILE = "harness/agents.json";

    private static final Set<String> TOP_FIELDS = Set.of("version", "agents");
    private static final Set<String> AGENT_FIELDS = Set.of("name", "role", "minTier", "tools", "writable");

    /** One specialist agent: its name, role sentence, minimum tier, tools and writable folders. */
    public record AgentSpec(String name, String role, ModelTier minTier, Set<String> tools, List<String> writable) {
    }

    private final LinkedHashMap<String, AgentSpec> agents;

    private AgentRegistry(LinkedHashMap<String, AgentSpec> agents) {
        this.agents = agents;
    }

    /** Reads the agent file as UTF-8 and parses it strictly. */
    public static AgentRegistry load(Path file) throws IOException {
        return parse(Files.readString(file, StandardCharsets.UTF_8));
    }

    /** Parses the agent file text strictly; any problem gives an IllegalArgumentException. */
    public static AgentRegistry parse(String json) {
        JsonElement root;
        try {
            root = JsonParser.parseString(json == null ? "" : json);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("the agent file is not valid JSON: " + e.getMessage());
        }
        if (root == null || !root.isJsonObject()) {
            throw new IllegalArgumentException("the agent file must be a JSON object");
        }
        JsonObject top = root.getAsJsonObject();
        for (String key : top.keySet()) {
            if (!TOP_FIELDS.contains(key)) {
                throw new IllegalArgumentException("unknown top-level field '" + key + "'");
            }
        }
        JsonElement version = top.get("version");
        if (version == null || !version.isJsonPrimitive() || !version.getAsJsonPrimitive().isNumber()
                || version.getAsDouble() != 1.0) {
            throw new IllegalArgumentException("version must be the number 1");
        }
        JsonElement list = top.get("agents");
        if (list == null || !list.isJsonArray() || list.getAsJsonArray().isEmpty()) {
            throw new IllegalArgumentException("agents must be a non-empty list");
        }
        LinkedHashMap<String, AgentSpec> map = new LinkedHashMap<>();
        int index = 0;
        for (JsonElement element : list.getAsJsonArray()) {
            index++;
            if (!element.isJsonObject()) {
                throw new IllegalArgumentException("agent number " + index + " must be a JSON object");
            }
            JsonObject a = element.getAsJsonObject();
            for (String key : a.keySet()) {
                if (!AGENT_FIELDS.contains(key)) {
                    throw new IllegalArgumentException("agent number " + index + " has an unknown field '" + key + "'");
                }
            }
            String where = "agent number " + index;
            String name = text(a, "name", where);
            if (name.isBlank()) {
                throw new IllegalArgumentException(where + " has a blank name");
            }
            if (map.containsKey(name)) {
                throw new IllegalArgumentException("agent '" + name + "' is listed twice");
            }
            where = "agent '" + name + "'";
            String role = text(a, "role", where);
            if (role.isBlank()) {
                throw new IllegalArgumentException(where + " has a blank role");
            }
            String tierText = text(a, "minTier", where);
            ModelTier tier;
            try {
                tier = ModelTier.parse(tierText);
            } catch (RuntimeException e) {
                throw new IllegalArgumentException(where + " has a bad minTier: " + e.getMessage());
            }
            if (tier == null) {
                throw new IllegalArgumentException(where + " has a bad minTier: '" + tierText + "'");
            }
            List<String> toolList = strings(a, "tools", where);
            if (toolList.isEmpty()) {
                throw new IllegalArgumentException(where + " has no tools");
            }
            for (String tool : toolList) {
                if (!DEFAULT_TOOLS.contains(tool)) {
                    throw new IllegalArgumentException(where + " has an unknown tool '" + tool
                            + "' (allowed: read_file, write_file, edit_file)");
                }
            }
            List<String> writable = strings(a, "writable", where);
            if (writable.isEmpty()) {
                throw new IllegalArgumentException(where + " has no writable folders");
            }
            for (String pattern : writable) {
                if (pattern.isBlank()) {
                    throw new IllegalArgumentException(where + " has a blank writable entry");
                }
            }
            map.put(name, new AgentSpec(name, role, tier,
                    Collections.unmodifiableSet(new LinkedHashSet<>(toolList)), List.copyOf(writable)));
        }
        return new AgentRegistry(map);
    }

    private static String text(JsonObject object, String field, String where) {
        JsonElement value = object.get(field);
        if (value == null || value.isJsonNull()) {
            throw new IllegalArgumentException(where + " is missing the field '" + field + "'");
        }
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException(where + ": the field '" + field + "' must be a text");
        }
        return value.getAsString();
    }

    private static List<String> strings(JsonObject object, String field, String where) {
        JsonElement value = object.get(field);
        if (value == null || !value.isJsonArray()) {
            throw new IllegalArgumentException(where + ": the field '" + field + "' must be a list");
        }
        JsonArray array = value.getAsJsonArray();
        List<String> result = new ArrayList<>();
        for (JsonElement item : array) {
            if (!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString()) {
                throw new IllegalArgumentException(where + ": the field '" + field + "' must hold only texts");
            }
            result.add(item.getAsString());
        }
        return result;
    }

    /** Returns the agent with this name, if it is defined. */
    public Optional<AgentSpec> find(String name) {
        return Optional.ofNullable(agents.get(name));
    }

    /** Returns the agent names in file order. */
    public List<String> names() {
        return List.copyOf(agents.keySet());
    }

    /** Returns the problems of letting this agent write these files at this tier; empty means fine. */
    public List<String> check(String agent, ModelTier tier, List<String> files) {
        AgentSpec spec = agent == null ? null : agents.get(agent);
        if (spec == null) {
            return List.of("unknown agent '" + agent + "' (known agents: " + String.join(", ", agents.keySet()) + ")");
        }
        List<String> problems = new ArrayList<>();
        if (files != null) {
            for (String file : files) {
                boolean ok = !unsafe(file)
                        && spec.writable().stream().anyMatch(glob -> AgentPolicy.globMatches(glob, file));
                if (!ok) {
                    problems.add("agent '" + agent + "' may not write '" + file + "'");
                }
            }
        }
        if (tier != null && tier.ordinal() > spec.minTier().ordinal()) {
            problems.add("agent '" + agent + "' needs at least the " + spec.minTier().label()
                    + " tier but the Stage asks for " + tier.label());
        }
        return problems;
    }

    /** Returns the problems of a Stage contract against this registry; empty means fine. */
    public List<String> check(StageContract c) {
        return check(c.agent(), c.model(), c.allowedFiles());
    }

    private static boolean unsafe(String file) {
        return file == null || file.contains("\\") || file.startsWith("/")
                || Arrays.asList(file.split("/")).contains("..");
    }

    /**
     * Refuses to start a Stage whose contract does not fit the agent file of the project.
     * When the project has no harness/agents.json nothing is checked.
     */
    public static void enforce(Path root, StageContract c) {
        Path file = root.resolve(FILE);
        if (!Files.isRegularFile(file)) {
            return;
        }
        AgentRegistry registry;
        try {
            registry = load(file);
        } catch (IOException | IllegalArgumentException e) {
            throw new StartRefusedException("cannot start " + c.id() + ": harness/agents.json is not usable: " + e.getMessage());
        }
        List<String> problems = registry.check(c);
        if (!problems.isEmpty()) {
            throw new StartRefusedException("cannot start " + c.id() + ": " + String.join("; ", problems));
        }
    }

    /**
     * Returns the tools the named agent may use. Without an agent file, or for an unknown
     * agent, all three file tools are returned. A broken agent file gives an IllegalStateException.
     */
    public static Set<String> toolsFor(Path root, String agent) {
        Path file = root.resolve(FILE);
        if (!Files.isRegularFile(file)) {
            return DEFAULT_TOOLS;
        }
        AgentRegistry registry;
        try {
            registry = load(file);
        } catch (IOException | IllegalArgumentException e) {
            throw new IllegalStateException("harness/agents.json is not usable: " + e.getMessage(), e);
        }
        return registry.find(agent).map(AgentSpec::tools).orElse(DEFAULT_TOOLS);
    }
}
