package com.algebra.lusql.harness.state;

import com.algebra.lusql.harness.io.AtomicFile;
import com.algebra.lusql.harness.json.JsonFields;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.Optional;

/**
 * Reads and writes {@code state/run.json}. Reading is strict: bad JSON, a missing or unknown field,
 * a wrong value or another format version is an error, never a guess. Writing is crash-safe: the
 * file is either the complete old version or the complete new one.
 */
public final class RunStateStore {

    /** The version number written into run.json. */
    public static final int FORMAT_VERSION = 1;

    private final Path file;

    public RunStateStore(Path file) {
        this.file = file;
    }

    /** The saved state, or empty if nothing has been saved yet. */
    public Optional<RunState> load() throws IOException {
        if (!Files.exists(file)) {
            return Optional.empty();
        }
        JsonFields fields = JsonFields.parse(Files.readString(file, StandardCharsets.UTF_8), "run.json",
                StateException::new);
        int version = fields.integer("version");
        String phase = fields.string("phase");
        String stage = fields.nullableString("stage");
        int attempt = fields.integer("attempt");
        String status = fields.string("status");
        Map<String, String> fingerprints = fields.stringMap("testFingerprints");
        String updatedAt = fields.string("updatedAt");
        fields.finish();

        if (version != FORMAT_VERSION) {
            throw new StateException("run.json: format version " + version + " is not supported (expected "
                    + FORMAT_VERSION + ")");
        }
        Instant time;
        try {
            time = Instant.parse(updatedAt);
        } catch (DateTimeParseException e) {
            throw new StateException("run.json: 'updatedAt' is not a valid time: '" + updatedAt + "'");
        }
        return Optional.of(new RunState(phase, stage, attempt, RunStatus.parse(status), fingerprints, time));
    }

    /** Saves the state, replacing the old file in one step. */
    public void save(RunState state) throws IOException {
        JsonObject object = new JsonObject();
        object.addProperty("version", FORMAT_VERSION);
        object.addProperty("phase", state.phase());
        object.addProperty("stage", state.stage());
        object.addProperty("attempt", state.attempt());
        object.addProperty("status", state.status().label());
        JsonObject fingerprints = new JsonObject();
        state.testFingerprints().forEach(fingerprints::addProperty);
        object.add("testFingerprints", fingerprints);
        object.addProperty("updatedAt", state.updatedAt().toString());
        AtomicFile.write(file, JsonFields.pretty(object).getBytes(StandardCharsets.UTF_8));
    }
}
