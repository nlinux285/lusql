package com.algebra.lusql.harness.agents;

import com.algebra.lusql.harness.contract.ModelTier;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * A written routing policy that says which model tier each role and difficulty gets,
 * which tier is the next stronger one for escalation, and which tiers to try, in order,
 * when a call on a tier fails. Instances are immutable once built.
 */
public final class RoutingPolicy {

    /** How hard a task is; used together with the role to pick a tier. */
    public enum Difficulty {
        EASY, NORMAL, HARD;

        /**
         * Parses a difficulty name in any letter case.
         *
         * @param text the name, for example easy, Normal or HARD
         * @return the matching difficulty
         * @throws IllegalArgumentException when the text is not a known difficulty
         */
        public static Difficulty parse(String text) {
            if (text != null) {
                String upper = text.trim().toUpperCase(Locale.ROOT);
                for (Difficulty d : values()) {
                    if (d.name().equals(upper)) {
                        return d;
                    }
                }
            }
            throw new IllegalArgumentException("unknown difficulty: " + text + " (expected easy, normal or hard)");
        }

        /** Returns the lower case name used in the policy file. */
        String key() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    private final Map<String, Map<Difficulty, ModelTier>> roles;
    private final Map<ModelTier, ModelTier> escalation;
    private final Map<ModelTier, List<ModelTier>> fallback;

    private RoutingPolicy(Map<String, Map<Difficulty, ModelTier>> roles,
                          Map<ModelTier, ModelTier> escalation,
                          Map<ModelTier, List<ModelTier>> fallback) {
        this.roles = roles;
        this.escalation = escalation;
        this.fallback = fallback;
    }

    /**
     * Reads a policy file as UTF-8 and parses it.
     *
     * @param file the policy file
     * @return the parsed policy
     * @throws IOException when the file cannot be read
     * @throws IllegalArgumentException when the content is not a valid policy
     */
    public static RoutingPolicy load(Path file) throws IOException {
        return fromJson(Files.readString(file, StandardCharsets.UTF_8));
    }

    /**
     * Parses a policy from JSON text with the parts roles, escalation and fallback.
     *
     * @param json the JSON text
     * @return the parsed policy
     * @throws IllegalArgumentException when the text is not a valid policy; the message says what is wrong
     */
    public static RoutingPolicy fromJson(String json) {
        if (json == null) {
            throw new IllegalArgumentException("routing policy text is null");
        }
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();

            Map<String, Map<Difficulty, ModelTier>> roles = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> role : part(root, "roles").entrySet()) {
                JsonObject levels = role.getValue().getAsJsonObject();
                Map<Difficulty, ModelTier> byDifficulty = new EnumMap<>(Difficulty.class);
                for (Difficulty d : Difficulty.values()) {
                    if (!levels.has(d.key()) || levels.get(d.key()).isJsonNull()) {
                        throw new IllegalArgumentException("role " + role.getKey() + " is missing difficulty: " + d.key());
                    }
                    byDifficulty.put(d, tier(levels.get(d.key()).getAsString()));
                }
                roles.put(role.getKey(), Collections.unmodifiableMap(byDifficulty));
            }

            Map<ModelTier, ModelTier> escalation = new EnumMap<>(ModelTier.class);
            for (Map.Entry<String, JsonElement> e : part(root, "escalation").entrySet()) {
                escalation.put(tier(e.getKey()), tier(e.getValue().getAsString()));
            }

            Map<ModelTier, List<ModelTier>> fallback = new EnumMap<>(ModelTier.class);
            for (Map.Entry<String, JsonElement> e : part(root, "fallback").entrySet()) {
                ModelTier from = tier(e.getKey());
                List<ModelTier> list = new ArrayList<>();
                for (JsonElement item : e.getValue().getAsJsonArray()) {
                    ModelTier to = tier(item.getAsString());
                    if (to == from) {
                        throw new IllegalArgumentException("fallback list of tier " + from.label() + " contains its own tier");
                    }
                    list.add(to);
                }
                fallback.put(from, List.copyOf(list));
            }

            return new RoutingPolicy(Collections.unmodifiableMap(roles), escalation, fallback);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("invalid routing policy: " + e.getMessage(), e);
        }
    }

    private static JsonObject part(JsonObject root, String name) {
        if (!root.has(name) || root.get(name).isJsonNull()) {
            throw new IllegalArgumentException("routing policy is missing part: " + name);
        }
        return root.get(name).getAsJsonObject();
    }

    private static ModelTier tier(String text) {
        try {
            return ModelTier.parse(text);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("unknown tier: " + text, e);
        }
    }

    /**
     * Returns the tier for a role and difficulty.
     *
     * @throws IllegalArgumentException when the role is not in the policy
     */
    public ModelTier tierFor(String role, Difficulty difficulty) {
        Map<Difficulty, ModelTier> byDifficulty = role == null ? null : roles.get(role);
        if (byDifficulty == null) {
            throw new IllegalArgumentException("unknown role: " + role);
        }
        if (difficulty == null) {
            throw new IllegalArgumentException("difficulty is null");
        }
        return byDifficulty.get(difficulty);
    }

    /** Returns the next stronger tier, or empty when the policy names none. */
    public Optional<ModelTier> escalate(ModelTier tier) {
        return Optional.ofNullable(tier == null ? null : escalation.get(tier));
    }

    /** Returns the fallback tiers in order as an unmodifiable list, empty when there are none. */
    public List<ModelTier> fallbacks(ModelTier tier) {
        List<ModelTier> list = tier == null ? null : fallback.get(tier);
        return list == null ? List.of() : list;
    }

    /** Returns the role names in the policy. */
    public Set<String> roles() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(roles.keySet()));
    }
}
