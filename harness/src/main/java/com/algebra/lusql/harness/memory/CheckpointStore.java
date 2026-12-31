package com.algebra.lusql.harness.memory;

import com.algebra.lusql.harness.policy.SecretRedactor;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * Durable, crash-safe storage of one JSON checkpoint file per task (dir/&lt;task&gt;.json).
 */
public final class CheckpointStore {

    public static final int VERSION = 1;
    static final int MAX_NOTE = 500;
    private static final String[] BLOCKED = {".env", "id_rsa", ".pem", "credentials", "secret"};
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private final Path dir;

    /** Thrown when a checkpoint file exists but cannot be used. */
    public static final class CheckpointException extends RuntimeException {
        public CheckpointException(String message) {
            super(message);
        }

        public CheckpointException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    public CheckpointStore(Path dir) {
        this.dir = Objects.requireNonNull(dir, "dir");
    }

    public Checkpoint save(Checkpoint c) throws IOException {
        Objects.requireNonNull(c, "checkpoint");
        Checkpoint clean = clean(c);
        Files.createDirectories(dir);
        Path target = dir.resolve(clean.task() + ".json");
        Path tmp = dir.resolve(clean.task() + ".json.tmp");
        String text = GSON.toJson(toJson(clean));
        try {
            Files.writeString(tmp, text, StandardCharsets.UTF_8);
            try {
                Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException atomicFailed) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
        return clean;
    }

    public Optional<Checkpoint> load(String task) throws IOException {
        checkName(task);
        Path file = dir.resolve(task + ".json");
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        Checkpoint c = read(file);
        if (!c.task().equals(task)) {
            throw new CheckpointException("Checkpoint file " + file.getFileName() + " belongs to task " + c.task() + ", not " + task);
        }
        return Optional.of(c);
    }

    public List<Checkpoint> loadStage(String stage) throws IOException {
        checkName(stage);
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        String prefix = stage + ".T";
        List<Path> files = new ArrayList<>();
        try (Stream<Path> s = Files.list(dir)) {
            s.filter(p -> {
                String n = p.getFileName().toString();
                return n.startsWith(prefix) && n.endsWith(".json") && Files.isRegularFile(p);
            }).forEach(files::add);
        }
        List<Checkpoint> out = new ArrayList<>();
        for (Path f : files) {
            Checkpoint c = read(f);
            String n = f.getFileName().toString();
            String expected = n.substring(0, n.length() - 5);
            if (!c.task().equals(expected) || !c.stage().equals(stage)) {
                throw new CheckpointException("Checkpoint file " + n + " contains task " + c.task() + " which does not match its file name");
            }
            out.add(c);
        }
        out.sort(Comparator.comparingLong((Checkpoint c) -> taskNumber(c.task())).thenComparing(Checkpoint::task));
        return List.copyOf(out);
    }

    static long taskNumber(String task) {
        int i = task.lastIndexOf(".T");
        try {
            return Long.parseLong(task.substring(i + 2));
        } catch (RuntimeException e) {
            return Long.MAX_VALUE;
        }
    }

    static boolean excluded(String path) {
        if (path == null || path.isEmpty()) {
            return true;
        }
        String p = path.toLowerCase(Locale.ROOT);
        for (String b : BLOCKED) {
            if (p.contains(b)) {
                return true;
            }
        }
        return p.startsWith("/") || p.contains("..") || p.indexOf((char) 92) >= 0 || p.indexOf(':') >= 0;
    }

    private static void checkName(String name) {
        if (name == null || name.isBlank() || name.contains("/") || name.indexOf((char) 92) >= 0
                || name.contains("..") || name.indexOf(':') >= 0) {
            throw new IllegalArgumentException("invalid name: " + name);
        }
    }

    private static Checkpoint clean(Checkpoint c) {
        List<String> files = new ArrayList<>();
        for (String f : c.filesTouched()) {
            if (!excluded(f)) {
                files.add(f);
            }
        }
        Map<String, String> hashes = new TreeMap<>();
        for (Map.Entry<String, String> e : c.fileHashes().entrySet()) {
            if (!excluded(e.getKey())) {
                hashes.put(e.getKey(), e.getValue());
            }
        }
        String note = SecretRedactor.redact(c.note() == null ? "" : c.note());
        if (note == null) {
            note = "";
        }
        if (note.length() > MAX_NOTE) {
            note = note.substring(0, MAX_NOTE);
        }
        return new Checkpoint(c.stage(), c.task(), c.testResult(), files, c.planHash(), hashes,
                c.source(), c.savedAt(), note);
    }

    private static JsonObject toJson(Checkpoint c) {
        JsonObject o = new JsonObject();
        o.addProperty("version", VERSION);
        o.addProperty("stage", c.stage());
        o.addProperty("task", c.task());
        o.addProperty("testResult", c.testResult());
        JsonArray files = new JsonArray();
        for (String f : c.filesTouched()) {
            files.add(f);
        }
        o.add("filesTouched", files);
        o.addProperty("planHash", c.planHash());
        JsonObject h = new JsonObject();
        for (String k : new TreeSet<>(c.fileHashes().keySet())) {
            h.addProperty(k, c.fileHashes().get(k));
        }
        o.add("fileHashes", h);
        o.addProperty("source", c.source());
        o.addProperty("savedAt", c.savedAt().toString());
        o.addProperty("note", c.note());
        return o;
    }

    private static Checkpoint read(Path file) throws IOException {
        String name = file.getFileName().toString();
        String text;
        try {
            text = Files.readString(file, StandardCharsets.UTF_8);
        } catch (CharacterCodingException e) {
            throw new CheckpointException("Checkpoint file " + name + " is not valid UTF-8 text", e);
        }
        JsonElement root;
        try {
            root = JsonParser.parseString(text);
        } catch (RuntimeException e) {
            throw new CheckpointException("Checkpoint file " + name + " is not valid JSON", e);
        }
        if (root == null || !root.isJsonObject()) {
            throw new CheckpointException("Checkpoint file " + name + " is not a JSON object");
        }
        JsonObject o = root.getAsJsonObject();
        try {
            JsonElement v = field(o, "version", name);
            if (!v.isJsonPrimitive() || v.getAsInt() != VERSION) {
                throw new CheckpointException("Checkpoint file " + name + " has unsupported version " + v);
            }
            String stage = string(o, "stage", name);
            String task = string(o, "task", name);
            String testResult = string(o, "testResult", name);
            JsonElement filesEl = field(o, "filesTouched", name);
            if (!filesEl.isJsonArray()) {
                throw new CheckpointException("Checkpoint file " + name + " has a filesTouched field that is not a list");
            }
            List<String> files = new ArrayList<>();
            for (JsonElement e : filesEl.getAsJsonArray()) {
                files.add(e.getAsString());
            }
            String planHash = string(o, "planHash", name);
            JsonElement hashesEl = field(o, "fileHashes", name);
            if (!hashesEl.isJsonObject()) {
                throw new CheckpointException("Checkpoint file " + name + " has a fileHashes field that is not an object");
            }
            Map<String, String> hashes = new TreeMap<>();
            for (Map.Entry<String, JsonElement> e : hashesEl.getAsJsonObject().entrySet()) {
                hashes.put(e.getKey(), e.getValue().getAsString());
            }
            String source = string(o, "source", name);
            Instant savedAt = Instant.parse(string(o, "savedAt", name));
            String note = string(o, "note", name);
            return new Checkpoint(stage, task, testResult, files, planHash, hashes, source, savedAt, note);
        } catch (CheckpointException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new CheckpointException("Checkpoint file " + name + " is invalid: " + e.getMessage(), e);
        }
    }

    private static JsonElement field(JsonObject o, String key, String name) {
        JsonElement e = o.get(key);
        if (e == null || e.isJsonNull()) {
            throw new CheckpointException("Checkpoint file " + name + " misses the field " + key);
        }
        return e;
    }

    private static String string(JsonObject o, String key, String name) {
        JsonElement e = field(o, key, name);
        if (!e.isJsonPrimitive()) {
            throw new CheckpointException("Checkpoint file " + name + " has a field " + key + " that is not text");
        }
        return e.getAsString();
    }
}
