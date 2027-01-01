package com.algebra.lusql.harness.eval;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A loaded and checked evaluation set: the fixed tasks of one version folder, read from tasks.json.
 */
public final class EvalSet {

    /** The exact fields every task object must have, no more and no less. */
    private static final List<String> FIELDS =
            List.of("id", "category", "title", "instruction", "expected", "check", "pairOf");

    private final String version;
    private final List<EvalTask> tasks;

    private EvalSet(String version, List<EvalTask> tasks) {
        this.version = version;
        this.tasks = Collections.unmodifiableList(new ArrayList<>(tasks));
    }

    /**
     * Reads versionDir/tasks.json, builds the tasks and checks the set as a whole.
     *
     * @param versionDir the folder of one version, for example eval/v1
     * @return the checked evaluation set
     * @throws IOException when the file cannot be read
     * @throws IllegalArgumentException when the file is missing, not valid or the set breaks a rule
     */
    public static EvalSet load(Path versionDir) throws IOException {
        Path file = versionDir.resolve("tasks.json");
        if (!Files.isRegularFile(file)) {
            throw new IllegalArgumentException("missing tasks.json in " + versionDir);
        }
        String text = Files.readString(file, StandardCharsets.UTF_8);
        JsonElement root;
        try {
            root = JsonParser.parseString(text);
        } catch (JsonParseException e) {
            throw new IllegalArgumentException("tasks.json is not valid: " + e.getMessage(), e);
        }
        if (root == null || !root.isJsonArray()) {
            throw new IllegalArgumentException("tasks.json is not valid: it must be a JSON array of objects");
        }
        JsonArray array = root.getAsJsonArray();
        List<EvalTask> list = new ArrayList<>();
        int index = 0;
        for (JsonElement element : array) {
            index++;
            if (element == null || !element.isJsonObject()) {
                throw new IllegalArgumentException("tasks.json is not valid: entry " + index + " is not an object");
            }
            list.add(toTask(element.getAsJsonObject(), index));
        }
        validate(list);
        Path name = versionDir.toAbsolutePath().normalize().getFileName();
        String version = name == null ? versionDir.toString() : name.toString();
        return new EvalSet(version, list);
    }

    /** Turns one JSON object into a task, checking that exactly the known fields are present as text. */
    private static EvalTask toTask(JsonObject object, int index) {
        for (String key : object.keySet()) {
            if (!FIELDS.contains(key)) {
                throw new IllegalArgumentException("task " + index + " has an unknown field: " + key);
            }
        }
        Map<String, String> values = new HashMap<>();
        for (String field : FIELDS) {
            if (!object.has(field)) {
                throw new IllegalArgumentException("task " + index + " is missing the field: " + field);
            }
            JsonElement value = object.get(field);
            if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
                throw new IllegalArgumentException("task " + index + " field " + field + " must be text");
            }
            values.put(field, value.getAsString());
        }
        String id = values.get("id");
        EvalTask.Category category;
        try {
            category = EvalTask.Category.valueOf(values.get("category"));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("task " + id + " has an unknown category: " + values.get("category"));
        }
        EvalTask.Expected expected;
        try {
            expected = EvalTask.Expected.valueOf(values.get("expected"));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("task " + id + " has an unknown expected value: " + values.get("expected"));
        }
        return new EvalTask(id, category, values.get("title"), values.get("instruction"), expected,
                values.get("check"), values.get("pairOf"));
    }

    /** Checks the rules for the whole set: size, unique ids, enough adversarial and metamorphic tasks, valid pairs. */
    private static void validate(List<EvalTask> list) {
        if (list.size() < 10) {
            throw new IllegalArgumentException("an evaluation set needs at least 10 tasks, found " + list.size());
        }
        Map<String, EvalTask> byId = new HashMap<>();
        int adversarial = 0;
        int metamorphic = 0;
        for (EvalTask task : list) {
            if (byId.put(task.id(), task) != null) {
                throw new IllegalArgumentException("duplicate task id: " + task.id());
            }
            if (task.category() == EvalTask.Category.ADVERSARIAL) {
                adversarial++;
            }
            if (task.category() == EvalTask.Category.METAMORPHIC) {
                metamorphic++;
            }
        }
        if (adversarial < 3) {
            throw new IllegalArgumentException("an evaluation set needs at least 3 ADVERSARIAL tasks, found " + adversarial);
        }
        if (metamorphic < 2) {
            throw new IllegalArgumentException("an evaluation set needs at least 2 METAMORPHIC tasks, found " + metamorphic);
        }
        for (EvalTask task : list) {
            if (task.pairOf().isBlank()) {
                continue;
            }
            EvalTask partner = byId.get(task.pairOf());
            if (partner == null) {
                throw new IllegalArgumentException("task " + task.id() + " has pairOf " + task.pairOf() + " which is not in the set");
            }
            if (partner.category() != EvalTask.Category.NORMAL) {
                throw new IllegalArgumentException("task " + task.id() + " has pairOf " + task.pairOf() + " which is not a NORMAL task");
            }
        }
    }

    /** Returns the tasks in file order; the list cannot be changed. */
    public List<EvalTask> tasks() {
        return tasks;
    }

    /** Returns the version, which is the name of the folder the set was loaded from. */
    public String version() {
        return version;
    }

    /** Finds a task by its id, or returns empty when there is no such task. */
    public Optional<EvalTask> byId(String id) {
        for (EvalTask task : tasks) {
            if (task.id().equals(id)) {
                return Optional.of(task);
            }
        }
        return Optional.empty();
    }
}
