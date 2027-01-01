package com.algebra.lusql.harness.eval;

import com.algebra.lusql.harness.io.AtomicFile;
import com.algebra.lusql.harness.io.Sha256;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Freezes an evaluation set version by storing the SHA-256 fingerprints of its files in a
 * manifest, and later checks that the files are still exactly the same.
 */
public final class EvalFreeze {

    /** The name of the manifest file inside a version folder. */
    public static final String MANIFEST = "manifest.json";

    /** The name of the task file inside a version folder. */
    public static final String TASKS = "tasks.json";

    /** The name of the scoring rules file inside a version folder. */
    public static final String SCORING = "SCORING.md";

    private EvalFreeze() {
    }

    /**
     * The result of a freeze check.
     *
     * @param ok true when no problem was found
     * @param problems every problem found, one text each
     */
    public record Verdict(boolean ok, List<String> problems) {
        /** Copies the problem list so that it cannot change later. */
        public Verdict {
            problems = List.copyOf(problems);
        }
    }

    /**
     * Freezes a version folder: validates the set, then writes manifest.json with the file hashes.
     *
     * @param versionDir the version folder, for example harness/eval/v1
     * @param clock the clock that gives the freeze time
     * @return a short report with the version and the set hash
     * @throws IOException if a file cannot be read or written
     */
    public static String freeze(Path versionDir, Clock clock) throws IOException {
        EvalSet.load(versionDir);
        Path scoring = versionDir.resolve(SCORING);
        if (!Files.isRegularFile(scoring)) {
            throw new IllegalArgumentException("missing SCORING.md in " + versionDir);
        }
        String version = versionName(versionDir);
        Path manifest = versionDir.resolve(MANIFEST);
        if (Files.exists(manifest)) {
            throw new IllegalStateException("eval set " + version
                    + " is already frozen; create a new version instead");
        }
        String scoringHash = Sha256.hex(Files.readAllBytes(scoring));
        String tasksHash = Sha256.hex(Files.readAllBytes(versionDir.resolve(TASKS)));
        String setHash = setHash(scoringHash, tasksHash);
        JsonObject root = new JsonObject();
        root.addProperty("version", version);
        root.addProperty("frozenAt", clock.instant().toString());
        JsonObject files = new JsonObject();
        files.addProperty(SCORING, scoringHash);
        files.addProperty(TASKS, tasksHash);
        root.add("files", files);
        root.addProperty("setHash", setHash);
        String text = new GsonBuilder().setPrettyPrinting().create().toJson(root) + "\n";
        AtomicFile.write(manifest, text.getBytes(StandardCharsets.UTF_8));
        return "froze eval set " + version + ": " + setHash;
    }

    /**
     * Checks a frozen version folder against its manifest and collects every problem.
     *
     * @param versionDir the version folder
     * @return the verdict with all problems found
     * @throws IOException if a file cannot be read
     */
    public static Verdict verify(Path versionDir) throws IOException {
        List<String> problems = new ArrayList<>();
        Path manifest = versionDir.resolve(MANIFEST);
        if (!Files.isRegularFile(manifest)) {
            problems.add("not frozen: manifest.json is missing");
            return new Verdict(false, problems);
        }
        JsonObject root;
        try {
            JsonElement parsed = JsonParser.parseString(
                    Files.readString(manifest, StandardCharsets.UTF_8));
            root = parsed.isJsonObject() ? parsed.getAsJsonObject() : new JsonObject();
        } catch (RuntimeException e) {
            root = new JsonObject();
        }
        JsonElement filesElement = root.get("files");
        JsonObject files = filesElement != null && filesElement.isJsonObject()
                ? filesElement.getAsJsonObject() : new JsonObject();
        for (String name : List.of(SCORING, TASKS)) {
            Path file = versionDir.resolve(name);
            String stored = text(files, name);
            if (!Files.isRegularFile(file)) {
                problems.add(name + " is missing");
            } else if (stored == null || !stored.equals(Sha256.hex(Files.readAllBytes(file)))) {
                problems.add(name + " was changed after the freeze");
            }
        }
        List<String> names = new ArrayList<>();
        try (Stream<Path> entries = Files.list(versionDir)) {
            entries.forEach(p -> names.add(p.getFileName().toString()));
        }
        names.sort(null);
        for (String name : names) {
            if (!name.equals(MANIFEST) && !name.equals(TASKS) && !name.equals(SCORING)) {
                problems.add(name + " is not part of the frozen set");
            }
        }
        String storedSet = text(root, "setHash");
        String scoringHash = text(files, SCORING);
        String tasksHash = text(files, TASKS);
        if (storedSet == null || scoringHash == null || tasksHash == null
                || !setHash(scoringHash, tasksHash).equals(storedSet)) {
            problems.add("manifest was edited");
        }
        return new Verdict(problems.isEmpty(), problems);
    }

    /** Computes the set hash from the two file hashes, in alphabetical order of the file names. */
    private static String setHash(String scoringHash, String tasksHash) {
        String text = SCORING + ":" + scoringHash + "\n" + TASKS + ":" + tasksHash + "\n";
        return Sha256.hex(text.getBytes(StandardCharsets.UTF_8));
    }

    /** Returns the string value of a field, or null when it is absent or not a string. */
    private static String text(JsonObject object, String key) {
        JsonElement element = object.get(key);
        if (element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
            return element.getAsString();
        }
        return null;
    }

    /** Returns the name of the version folder. */
    private static String versionName(Path versionDir) {
        Path name = versionDir.toAbsolutePath().normalize().getFileName();
        return name == null ? "" : name.toString();
    }
}
