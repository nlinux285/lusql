package com.algebra.lusql.harness.log;

import com.algebra.lusql.harness.io.AtomicFile;
import com.algebra.lusql.harness.io.Sha256;
import com.algebra.lusql.harness.json.JsonFields;
import com.algebra.lusql.harness.policy.SecretRedactor;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Writes LOG.md. It can only add to the end, and it notices if anything older was changed.
 *
 * <p>How: after every append it saves a checkpoint (length and SHA-256 fingerprint of the whole
 * file). Before the next append it checks that the first part of the file still matches the
 * checkpoint. If an old entry was edited, shortened or deleted, it throws
 * {@link LogTamperedException} and writes nothing. Text added to the end by other means (for
 * example by hand) is accepted, because the old part is unchanged. Without a checkpoint, the
 * current file is taken as the starting point.
 *
 * <p>Text inside an entry is indented so that it can never start a line with {@code ###}: an entry
 * cannot fake the header of another entry.
 */
public final class LogWriter {

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final Path logFile;
    private final Path checkpointFile;
    private final Clock clock;

    public LogWriter(Path logFile, Path checkpointFile, Clock clock) {
        this.logFile = logFile;
        this.checkpointFile = checkpointFile;
        this.clock = clock;
    }

    /** Adds one entry at the end of the log. */
    public void append(LogEntry entry) throws IOException {
        byte[] existing = readLog();
        verifyPrefix(existing);

        byte[] addition = (separatorFor(existing) + render(entry)).getBytes(StandardCharsets.UTF_8);
        Files.write(logFile, addition, StandardOpenOption.CREATE, StandardOpenOption.APPEND);

        byte[] whole = new byte[existing.length + addition.length];
        System.arraycopy(existing, 0, whole, 0, existing.length);
        System.arraycopy(addition, 0, whole, existing.length, addition.length);
        writeCheckpoint(whole);
    }

    /** Checks that nothing older was changed, without writing anything. */
    public void verify() throws IOException {
        verifyPrefix(readLog());
    }

    private byte[] readLog() throws IOException {
        return Files.exists(logFile) ? Files.readAllBytes(logFile) : new byte[0];
    }

    private void verifyPrefix(byte[] existing) throws IOException {
        if (!Files.exists(checkpointFile)) {
            return;
        }
        JsonFields fields = JsonFields.parse(
                Files.readString(checkpointFile, StandardCharsets.UTF_8), "log checkpoint", LogTamperedException::new);
        int length = fields.integer("length");
        String fingerprint = fields.string("sha256");
        fields.finish();
        if (length < 0 || existing.length < length) {
            throw new LogTamperedException(logFile.getFileName() + " is shorter than its checkpoint records: "
                    + "old content was removed. Nothing was written.");
        }
        if (!Sha256.hex(existing, length).equals(fingerprint)) {
            throw new LogTamperedException("an older part of " + logFile.getFileName()
                    + " was changed. The log is append-only. Nothing was written.");
        }
    }

    private void writeCheckpoint(byte[] whole) throws IOException {
        JsonObject object = new JsonObject();
        object.addProperty("length", whole.length);
        object.addProperty("sha256", Sha256.hex(whole));
        AtomicFile.write(checkpointFile, JsonFields.pretty(object).getBytes(StandardCharsets.UTF_8));
    }

    /** What must come before a new entry so that exactly one blank line separates entries. */
    private static String separatorFor(byte[] existing) {
        if (existing.length == 0) {
            return "";
        }
        int newlines = 0;
        for (int i = existing.length - 1; i >= 0; i--) {
            byte b = existing[i];
            if (b == '\n') {
                newlines++;
            } else if (b != '\r') {
                break;
            }
        }
        if (newlines >= 2) {
            return "";
        }
        return newlines == 1 ? "\n" : "\n\n";
    }

    private String render(LogEntry entry) {
        String files = entry.filesChanged().isEmpty() ? "none" : String.join(", ", entry.filesChanged());
        return "### " + ZonedDateTime.now(clock).format(STAMP) + " | " + entry.id() + " | " + entry.agent() + "\n"
                + "- Action: " + indented(entry.action()) + "\n"
                + "- Files changed: " + indented(files) + "\n"
                + "- Test run: " + indented(entry.testRun()) + "\n"
                + "- Attempts: " + entry.attempts() + "\n"
                + "- Decisions or deviations: " + indented(entry.decisions()) + "\n";
    }

    /** Keeps multi-line text inside its bullet: every continuation line gets two spaces in front. */
    private static String indented(String text) {
        String clean = SecretRedactor.redact(text);
        return clean.replace("\r\n", "\n").replace("\r", "\n").replace("\n", "\n  ");
    }
}
