package com.algebra.lusql.harness.contract;

import com.algebra.lusql.harness.json.JsonFields;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The "Stage form": everything the controller needs to run one Stage. A vague order is not
 * accepted: every field must be present and valid, or the form is rejected before any work starts.
 *
 * @param id               the Stage ID, for example {@code P4.S1}
 * @param goal             one sentence: what is true when the Stage is done
 * @param agent            the owner agent, for example {@code storage-agent}
 * @param model            the model tier the owner agent uses
 * @param allowedFiles     the only files the Stage may change (relative to the project, forward slashes)
 * @param interfaceSpec    the interface the Stage builds or relies on
 * @param dependsOn        Stages that must be finished first (may be empty)
 * @param testCommand      the exact command that tests this Stage
 * @param outOfScope       what must not be touched
 * @param maxAttempts      the fix budget: how many different fix attempts are allowed (1 to 3)
 * @param timeLimitMinutes the fix budget in minutes
 */
public record StageContract(
        String id,
        String goal,
        String agent,
        ModelTier model,
        List<String> allowedFiles,
        String interfaceSpec,
        List<String> dependsOn,
        String testCommand,
        String outOfScope,
        int maxAttempts,
        int timeLimitMinutes) {

    /** The most fix attempts any Stage may have (CLAUDE.md section 9). */
    public static final int MAX_ATTEMPTS_LIMIT = 3;

    private static final Pattern STAGE_ID = Pattern.compile("P\\d+\\.[A-Z]\\d+");

    public StageContract {
        id = requireMatching(id, "id", STAGE_ID, "a Stage ID like P4.S1");
        goal = requireText(goal, "goal");
        agent = requireText(agent, "agent");
        if (model == null) {
            throw new ContractException("field 'model' is missing");
        }
        allowedFiles = safePaths(allowedFiles);
        interfaceSpec = requireText(interfaceSpec, "interface");
        dependsOn = stageIds(dependsOn, id);
        testCommand = requireText(testCommand, "testCommand");
        outOfScope = requireText(outOfScope, "outOfScope");
        if (maxAttempts < 1 || maxAttempts > MAX_ATTEMPTS_LIMIT) {
            throw new ContractException(
                    "field 'maxAttempts' must be between 1 and " + MAX_ATTEMPTS_LIMIT + " but was " + maxAttempts);
        }
        if (timeLimitMinutes < 1) {
            throw new ContractException("field 'timeLimitMinutes' must be at least 1 but was " + timeLimitMinutes);
        }
    }

    /** Builds a form from JSON text. Missing, unknown or wrongly typed fields are rejected. */
    public static StageContract parse(String json) {
        JsonFields fields = JsonFields.parse(json, "Stage form", ContractException::new);
        String id = fields.string("id");
        String goal = fields.string("goal");
        String agent = fields.string("agent");
        String model = fields.string("model");
        List<String> allowedFiles = fields.stringList("allowedFiles");
        String interfaceSpec = fields.string("interface");
        List<String> dependsOn = fields.stringList("dependsOn");
        String testCommand = fields.string("testCommand");
        String outOfScope = fields.string("outOfScope");
        int maxAttempts = fields.integer("maxAttempts");
        int timeLimitMinutes = fields.integer("timeLimitMinutes");
        fields.finish();
        return new StageContract(id, goal, agent, ModelTier.parse(model), allowedFiles, interfaceSpec, dependsOn,
                testCommand, outOfScope, maxAttempts, timeLimitMinutes);
    }

    /** Reads and parses a form file (UTF-8). */
    public static StageContract load(Path file) throws IOException {
        return parse(Files.readString(file, StandardCharsets.UTF_8));
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new ContractException("field '" + field + "' must not be empty");
        }
        return value.strip();
    }

    private static String requireMatching(String value, String field, Pattern pattern, String expected) {
        String text = requireText(value, field);
        if (!pattern.matcher(text).matches()) {
            throw new ContractException("field '" + field + "' must be " + expected + " but was '" + text + "'");
        }
        return text;
    }

    private static List<String> safePaths(List<String> paths) {
        if (paths == null || paths.isEmpty()) {
            throw new ContractException("field 'allowedFiles' must list at least one file");
        }
        List<String> safe = new ArrayList<>();
        for (String path : paths) {
            String text = requireText(path, "allowedFiles");
            boolean absolute = text.startsWith("/") || text.contains(":");
            boolean backslash = text.contains("\\");
            boolean escapes = List.of(text.split("/")).contains("..");
            if (absolute || backslash || escapes) {
                throw new ContractException("field 'allowedFiles' must hold relative paths inside the project "
                        + "with forward slashes, but has '" + text + "'");
            }
            safe.add(text);
        }
        return List.copyOf(safe);
    }

    private static List<String> stageIds(List<String> ids, String ownId) {
        if (ids == null) {
            throw new ContractException("field 'dependsOn' is missing");
        }
        List<String> checked = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String id : ids) {
            String text = requireMatching(id, "dependsOn", STAGE_ID, "Stage IDs like P4.S1");
            if (text.equals(ownId)) {
                throw new ContractException("field 'dependsOn' must not contain the Stage itself (" + text + ")");
            }
            if (!seen.add(text)) {
                throw new ContractException("field 'dependsOn' lists '" + text + "' twice");
            }
            checked.add(text);
        }
        return List.copyOf(checked);
    }
}
