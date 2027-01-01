package com.algebra.lusql.harness.tools;

import com.algebra.lusql.harness.policy.ActionClass;
import com.algebra.lusql.harness.policy.PolicyEngine;
import com.algebra.lusql.harness.policy.ProposedAction;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;

/**
 * Replaces one exact piece of text in an existing file. The piece must occur exactly once
 * (overlapping occurrences count); otherwise nothing is changed. Everything else in the file stays
 * byte for byte the same, including line endings. It passes the same path guard and policy as
 * write_file.
 */
public final class EditFileTool implements Tool {

    public static final String NAME = "edit_file";

    private final PathGuard guard;
    private final AgentPolicy policy;

    public EditFileTool(PathGuard guard, AgentPolicy policy) {
        this.guard = Objects.requireNonNull(guard, "guard");
        this.policy = Objects.requireNonNull(policy, "policy");
    }

    @Override
    public ToolSpec spec() {
        return ToolSpec.builder(NAME)
                .required("path", ToolSpec.ArgType.STRING)
                .required("old_text", ToolSpec.ArgType.STRING)
                .required("new_text", ToolSpec.ArgType.STRING)
                .build();
    }

    @Override
    public ToolResult run(String agentName, Map<String, Object> args) throws Exception {
        String rel = text(args, "path");
        String oldText = text(args, "old_text");
        String newText = text(args, "new_text");
        if (rel == null || oldText == null || newText == null) {
            return ToolResult.invalidArgs("path, old_text and new_text are required text arguments");
        }
        Path path;
        try {
            path = guard.resolve(rel);
        } catch (PathGuard.PathRefusedException e) {
            return ToolResult.denied(e.getMessage());
        }
        String name = guard.relativeName(path);
        if (new PolicyEngine().classify(new ProposedAction(ProposedAction.Kind.WRITE_FILE, rel)) == ActionClass.DENY) {
            return ToolResult.denied("editing this path is not allowed: " + rel);
        }
        if (!policy.mayWrite(agentName, name)) {
            return ToolResult.denied("agent '" + agentName + "' may not write '" + name + "'");
        }
        if (oldText.isEmpty()) {
            return ToolResult.invalidArgs("old_text must not be empty");
        }
        if (!Files.isRegularFile(path)) {
            return ToolResult.failed("no such file: " + rel);
        }
        if (Files.size(path) > StandardTools.MAX_READ_BYTES) {
            return ToolResult.failed("file is too large: " + rel);
        }
        String content;
        try {
            content = Files.readString(path, StandardCharsets.UTF_8);
        } catch (CharacterCodingException e) {
            return ToolResult.failed("the file is not UTF-8 text: " + rel);
        }
        int hits = 0;
        int first = -1;
        int from = 0;
        while (from <= content.length()) {
            int index = content.indexOf(oldText, from);
            if (index < 0) {
                break;
            }
            hits++;
            if (first < 0) {
                first = index;
            }
            from = index + 1;
        }
        if (hits == 0) {
            return ToolResult.failed("old_text was not found in " + rel + "; nothing was changed");
        }
        if (hits > 1) {
            return ToolResult.failed("old_text was found " + hits + " times in " + rel
                    + "; add more surrounding text so that it is unique; nothing was changed");
        }
        String result = content.substring(0, first) + newText + content.substring(first + oldText.length());
        if (result.length() > StandardTools.MAX_WRITE_CHARS) {
            return ToolResult.invalidArgs("the result would be too large");
        }
        Files.writeString(path, result, StandardCharsets.UTF_8);
        return ToolResult.ok("edited " + name + ": replaced 1 piece (" + oldText.length() + " -> "
                + newText.length() + " characters)");
    }

    private static String text(Map<String, Object> args, String key) {
        if (args == null) {
            return null;
        }
        Object value = args.get(key);
        return value instanceof String s ? s : null;
    }
}
