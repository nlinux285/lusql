package com.algebra.lusql.harness.policy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.harness.log.LogEntry;
import com.algebra.lusql.harness.log.LogWriter;
import com.algebra.lusql.harness.trace.TraceWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class P2S9RedactTest {

    private static final String R = "[REDACTED]";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-30T12:05:00Z"), ZoneOffset.UTC);

    @TempDir
    Path dir;

    private static void assertGone(String input, String secret) {
        String out = SecretRedactor.redact(input);
        assertFalse(out.contains(secret), "secret still present: " + out);
        assertTrue(out.contains(R), "no [REDACTED] in: " + out);
    }

    @Test
    void privateKeyBlockIsRedacted() {
        String text = "before\n-----BEGIN RSA PRIVATE KEY-----\nMIIEfakeKEYmaterial123\n-----END RSA PRIVATE KEY-----\nafter";
        String out = SecretRedactor.redact(text);
        assertFalse(out.contains("MIIEfakeKEYmaterial123"));
        assertTrue(out.contains(R));
        assertTrue(out.startsWith("before\n"));
        assertTrue(out.endsWith("\nafter"));
    }

    @Test
    void privateKeyBlockWithoutEndIsRedactedToEnd() {
        String text = "head\n-----BEGIN PRIVATE KEY-----\nMIIEfakeKEYmaterial456\nmore";
        String out = SecretRedactor.redact(text);
        assertFalse(out.contains("MIIEfakeKEYmaterial456"));
        assertFalse(out.contains("more"));
        assertTrue(out.contains(R));
        assertTrue(out.startsWith("head\n"));
    }

    @Test
    void tokensAreRedacted() {
        assertGone("key sk-FAKEFAKEFAKEFAKEFAKE1234 here", "sk-FAKEFAKEFAKEFAKEFAKE1234");
        assertGone("gh ghp_abcdefghijklmnopqrstuvwxyz12 x", "ghp_abcdefghijklmnopqrstuvwxyz12");
        assertGone("gh gho_ABCDEFGHIJKLMNOPQRST1234", "gho_ABCDEFGHIJKLMNOPQRST1234");
        assertGone("pat github_pat_11ABCDEFG_abcdefghijklmnop", "github_pat_11ABCDEFG_abcdefghijklmnop");
        assertGone("aws AKIAABCDEFGHIJKLMNOP end", "AKIAABCDEFGHIJKLMNOP");
        assertGone("slack xoxb-1234567890-abcdefghij", "xoxb-1234567890-abcdefghij");
    }

    @Test
    void bearerKeepsWord() {
        String out = SecretRedactor.redact("Authorization: Bearer abcdefghijklmnop1234.xyz");
        assertFalse(out.contains("abcdefghijklmnop1234"));
        assertTrue(out.contains("Bearer " + R));
    }

    @Test
    void keyValueIsRedacted() {
        assertEquals("password=" + R, SecretRedactor.redact("password=hunter2"));
        assertEquals("\"token\": \"" + R + "\"", SecretRedactor.redact("\"token\": \"abc123\""));
        assertGone("API_KEY = 'zzsecretzz'", "zzsecretzz");
        assertGone("secret: s3cr3tvalue, next", "s3cr3tvalue");
    }

    @Test
    void harmlessTextIsUnchanged() {
        String[] texts = {
            "the tokens used were 500",
            "password rules are strict",
            "public int sum(List<Integer> values) {\n    int total = 0;\n    for (int v : values) {\n        total += v;\n    }\n    return total;\n}\n"
        };
        for (String t : texts) {
            assertEquals(t, SecretRedactor.redact(t));
        }
    }

    @Test
    void nullGivesEmpty() {
        assertEquals("", SecretRedactor.redact(null));
    }

    @Test
    void redactIsIdempotent() {
        String text = "password=hunter2\nBearer abcdefghijklmnop1234\nsk-FAKEFAKEFAKEFAKEFAKE1234\n\"token\": \"abc\"\n"
                + "-----BEGIN EC PRIVATE KEY-----\nabc\n-----END EC PRIVATE KEY-----";
        String once = SecretRedactor.redact(text);
        assertEquals(once, SecretRedactor.redact(once));
    }

    @Test
    void lineBreaksAreKept() {
        assertEquals("line1\r\npassword=" + R + "\nline3\n",
                SecretRedactor.redact("line1\r\npassword=hunter2\nline3\n"));
    }

    private String traceWith(String result) throws Exception {
        Path file = dir.resolve("trace-" + System.nanoTime() + ".jsonl");
        TraceWriter writer = new TraceWriter(file, "run1", CLOCK);
        TraceWriter.Span root = writer.open(null, "stage", "controller", "none");
        writer.event(root, "write_file", "agent", "strong", result, 0, 0.0, 1);
        root.close("done");
        return Files.readString(file, StandardCharsets.UTF_8);
    }

    @Test
    void traceHasNoSecrets() throws Exception {
        String a = traceWith("wrote key sk-FAKEFAKEFAKEFAKEFAKE1234 to file");
        assertFalse(a.contains("sk-FAKEFAKEFAKEFAKEFAKE1234"));
        assertTrue(a.contains(R));
        String b = traceWith("config password=hunter2hunter2 set");
        assertFalse(b.contains("hunter2"));
        assertTrue(b.contains(R));
    }

    @Test
    void traceSecretAcrossCutIsGone() throws Exception {
        String t = traceWith("x".repeat(280) + " password=hunter2cutme");
        assertFalse(t.contains("hunter2"));
        assertFalse(t.contains("cutme"));
    }

    @Test
    void logHasNoSecrets() throws Exception {
        Path log = dir.resolve("LOG.md");
        Path checkpoint = dir.resolve("log.checkpoint.json");
        LogWriter writer = new LogWriter(log, checkpoint, CLOCK);
        writer.append(new LogEntry("P2.S9", "harness-agent", "used AKIAABCDEFGHIJKLMNOP\nsecond line", List.of(),
                "passed", 1, "token: abcdef123456"));
        String text = Files.readString(log, StandardCharsets.UTF_8);
        assertFalse(text.contains("AKIAABCDEFGHIJKLMNOP"));
        assertFalse(text.contains("abcdef123456"));
        assertTrue(text.contains(R));
        assertTrue(text.contains("second line"));
        writer.append(new LogEntry("P2.S9b", "harness-agent", "plain action", List.of(), "passed", 1, "none"));
        writer.verify();
        String after = Files.readString(log, StandardCharsets.UTF_8);
        assertTrue(after.startsWith(text));
        assertTrue(after.contains("plain action"));
    }
}
