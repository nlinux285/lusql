package com.algebra.lusql.harness.approval;

import com.algebra.lusql.harness.io.AtomicFile;
import com.algebra.lusql.harness.json.JsonFields;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * The record of what the human has approved, in {@code state/approvals.json}. An ID is either a Stage
 * (P4.S1) or a Phase (P4). It is only ever added to; one ID cannot be approved twice. Reading is strict.
 */
public final class ApprovalStore {

    public static final int FORMAT_VERSION = 1;
    /** Written by the harness when the human typed --approve. */
    public static final String SOURCE_HARNESS = "harness";
    /** Written by hand for approvals the human gave in chat before the harness existed. */
    public static final String SOURCE_MANUAL = "manual-record";

    private static final Pattern ID = Pattern.compile("P\\d+(\\.[A-Z]\\d+)?");

    /** One approval. */
    public record Approval(String id, String source, Instant recordedAt, String note) {
    }

    private final Path file;

    public ApprovalStore(Path file) {
        this.file = file;
    }

    /** All approvals by ID, in the order they were recorded. Empty if the file does not exist. */
    public Map<String, Approval> load() throws IOException {
        Map<String, Approval> approvals = new LinkedHashMap<>();
        if (!Files.exists(file)) {
            return approvals;
        }
        JsonObject root;
        try {
            JsonElement element = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            if (!element.isJsonObject()) {
                throw new ApprovalException("approvals.json must be one JSON object");
            }
            root = element.getAsJsonObject();
        } catch (JsonParseException e) {
            throw new ApprovalException("approvals.json is not valid JSON: " + e.getMessage());
        }
        for (String key : root.keySet()) {
            if (!key.equals("version") && !key.equals("approved")) {
                throw new ApprovalException("approvals.json: unknown field '" + key + "'");
            }
        }
        if (!root.has("version") || !root.get("version").isJsonPrimitive()
                || !root.get("version").getAsJsonPrimitive().isNumber() || root.get("version").getAsInt() != FORMAT_VERSION) {
            throw new ApprovalException("approvals.json: 'version' must be " + FORMAT_VERSION);
        }
        if (!root.has("approved") || !root.get("approved").isJsonArray()) {
            throw new ApprovalException("approvals.json: 'approved' must be a list");
        }
        for (JsonElement item : root.getAsJsonArray("approved")) {
            if (!item.isJsonObject()) {
                throw new ApprovalException("approvals.json: every entry of 'approved' must be an object");
            }
            JsonFields fields = JsonFields.parse(item.toString(), "approvals.json entry", ApprovalException::new);
            String id = fields.string("id");
            String source = fields.string("source");
            String recordedAt = fields.string("recordedAt");
            String note = fields.string("note");
            fields.finish();
            requireValidId(id);
            if (source.isBlank()) {
                throw new ApprovalException("approvals.json: the source of " + id + " is empty");
            }
            Instant time;
            try {
                time = Instant.parse(recordedAt);
            } catch (DateTimeParseException e) {
                throw new ApprovalException("approvals.json: 'recordedAt' of " + id + " is not a valid time");
            }
            if (approvals.put(id, new Approval(id, source, time, note)) != null) {
                throw new ApprovalException("approvals.json: " + id + " is listed twice");
            }
        }
        return approvals;
    }

    public boolean isApproved(String id) throws IOException {
        return load().containsKey(id);
    }

    /** Adds one approval. Fails if the ID is not a Stage or Phase ID or is already approved. */
    public void approve(String id, String source, Instant at, String note) throws IOException {
        store(id, source, at, note, false);
    }

    /** Replaces the record of an ID that is already approved (approved again by the human). Fails if the ID was never approved. */
    public void approveAgain(String id, String source, Instant at, String note) throws IOException {
        store(id, source, at, note, true);
    }

    private void store(String id, String source, Instant at, String note, boolean again) throws IOException {
        requireValidId(id);
        Map<String, Approval> approvals = load();
        if (approvals.containsKey(id) != again) {
            throw new ApprovalException(again ? id + " has not been approved before" : id + " is already approved");
        }
        approvals.put(id, new Approval(id, source, at, note));
        JsonArray list = new JsonArray();
        for (Approval approval : approvals.values()) {
            JsonObject entry = new JsonObject();
            entry.addProperty("id", approval.id());
            entry.addProperty("source", approval.source());
            entry.addProperty("recordedAt", approval.recordedAt().toString());
            entry.addProperty("note", approval.note());
            list.add(entry);
        }
        JsonObject root = new JsonObject();
        root.addProperty("version", FORMAT_VERSION);
        root.add("approved", list);
        AtomicFile.write(file, JsonFields.pretty(root).getBytes(StandardCharsets.UTF_8));
    }

    private static void requireValidId(String id) {
        if (id == null || !ID.matcher(id).matches()) {
            throw new ApprovalException("'" + id + "' is not a Stage ID (like P4.S1) or a Phase ID (like P4)");
        }
    }
}
