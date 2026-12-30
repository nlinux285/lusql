package com.algebra.lusql.harness.gate;

import com.algebra.lusql.harness.io.AtomicFile;
import com.algebra.lusql.harness.json.JsonFields;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Optional;

/** Keeps the one open test dispute in {@code state/dispute.json}. Reading is strict, writing is atomic. */
public final class DisputeStore {

    private final Path file;

    public DisputeStore(Path file) {
        this.file = file;
    }

    public Optional<DisputeNote> load() throws IOException {
        if (!Files.exists(file)) {
            return Optional.empty();
        }
        JsonFields fields = JsonFields.parse(Files.readString(file, StandardCharsets.UTF_8), "dispute.json",
                GateException::new);
        String stage = fields.string("stage");
        String test = fields.string("test");
        String reason = fields.string("reason");
        String filedAt = fields.string("filedAt");
        fields.finish();
        try {
            return Optional.of(new DisputeNote(stage, test, reason, Instant.parse(filedAt)));
        } catch (DateTimeParseException e) {
            throw new GateException("dispute.json: 'filedAt' is not a valid time: '" + filedAt + "'");
        }
    }

    public void save(DisputeNote note) throws IOException {
        JsonObject object = new JsonObject();
        object.addProperty("stage", note.stage());
        object.addProperty("test", note.test());
        object.addProperty("reason", note.reason());
        object.addProperty("filedAt", note.filedAt().toString());
        AtomicFile.write(file, JsonFields.pretty(object).getBytes(StandardCharsets.UTF_8));
    }

    /** Removes the dispute (it was decided). Does nothing if there is none. */
    public void clear() throws IOException {
        Files.deleteIfExists(file);
    }
}
