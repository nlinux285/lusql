package com.algebra.lusql.harness.tools;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Per-agent allow-lists: which tools an agent may call and which project paths it may write.
 * Write rules are glob patterns on project-relative paths with '/' separators:
 * '**' matches any characters including '/', '*' matches any characters except '/',
 * '?' matches one character except '/'. A matching deny pattern always wins over an allow pattern.
 * An agent that is not in the policy may do nothing.
 */
public final class AgentPolicy {

    /** Rules of one agent. */
    public record AgentRules(Set<String> tools, List<String> writable, List<String> denied) {
        public AgentRules {
            tools = Collections.unmodifiableSet(new LinkedHashSet<>(Objects.requireNonNull(tools, "tools")));
            writable = List.copyOf(Objects.requireNonNull(writable, "writable"));
            denied = List.copyOf(Objects.requireNonNull(denied, "denied"));
        }
    }

    private final Map<String, AgentRules> rules;

    private AgentPolicy(Map<String, AgentRules> rules) {
        this.rules = Collections.unmodifiableMap(new LinkedHashMap<>(rules));
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * The standard policy.
     * docs-agent may write markdown files and docs/, never src/.
     * parser-agent may write the parser package and its tests, never the storage package.
     */
    public static AgentPolicy standard() {
        return builder()
                .agent("docs-agent",
                        Set.of("read_file", "write_file"),
                        List.of("*.md", "**/*.md", "docs/**"),
                        List.of("src/**", "**/src/**"))
                .agent("parser-agent",
                        Set.of("read_file", "write_file", "run_gradle_test"),
                        List.of("**/src/main/java/**/parser/**", "**/src/test/java/**/parser/**",
                                "src/main/java/**/parser/**", "src/test/java/**/parser/**"),
                        List.of("**/storage/**", "storage/**"))
                .agent("test-agent",
                        Set.of("read_file", "run_gradle_test", "run_script"),
                        List.of(),
                        List.of("**"))
                .build();
    }

    public Set<String> agents() {
        return rules.keySet();
    }

    public AgentRules rulesOf(String agentName) {
        return agentName == null ? null : rules.get(agentName);
    }

    /** True when the agent is known and the tool is in its allow-list. */
    public boolean mayUseTool(String agentName, String toolName) {
        AgentRules r = rulesOf(agentName);
        return r != null && toolName != null && r.tools().contains(toolName);
    }

    /** True when the project-relative path matches an allow pattern of the agent and no deny pattern. */
    public boolean mayWrite(String agentName, String relativePath) {
        AgentRules r = rulesOf(agentName);
        if (r == null || relativePath == null || relativePath.isEmpty()) {
            return false;
        }
        String path = relativePath.replace('\\', '/');
        for (String pattern : r.denied()) {
            if (globMatches(pattern, path)) {
                return false;
            }
        }
        for (String pattern : r.writable()) {
            if (globMatches(pattern, path)) {
                return true;
            }
        }
        return false;
    }

    /** Glob match of a whole path. */
    public static boolean globMatches(String pattern, String path) {
        if (pattern == null || path == null) {
            return false;
        }
        return match(pattern, 0, path, 0);
    }

    private static boolean match(String p, int pi, String s, int si) {
        while (pi < p.length()) {
            char c = p.charAt(pi);
            if (c == '*') {
                boolean dbl = pi + 1 < p.length() && p.charAt(pi + 1) == '*';
                if (dbl) {
                    int next = pi + 2;
                    if (next < p.length() && p.charAt(next) == '/' && match(p, next + 1, s, si)) {
                        return true;
                    }
                    for (int k = si; k <= s.length(); k++) {
                        if (match(p, next, s, k)) {
                            return true;
                        }
                    }
                    return false;
                }
                for (int k = si; k <= s.length(); k++) {
                    if (match(p, pi + 1, s, k)) {
                        return true;
                    }
                    if (k < s.length() && s.charAt(k) == '/') {
                        break;
                    }
                }
                return false;
            }
            if (si >= s.length()) {
                return false;
            }
            if (c == '?') {
                if (s.charAt(si) == '/') {
                    return false;
                }
            } else if (c != s.charAt(si)) {
                return false;
            }
            pi++;
            si++;
        }
        return si == s.length();
    }

    /** Builder for a policy. */
    public static final class Builder {
        private final Map<String, AgentRules> rules = new LinkedHashMap<>();

        private Builder() {
        }

        public Builder agent(String agentName, Set<String> tools, List<String> writable, List<String> denied) {
            Objects.requireNonNull(agentName, "agentName");
            if (agentName.isBlank()) {
                throw new IllegalArgumentException("agent name must not be blank");
            }
            rules.put(agentName, new AgentRules(tools, writable, denied));
            return this;
        }

        public AgentPolicy build() {
            return new AgentPolicy(rules);
        }
    }
}
