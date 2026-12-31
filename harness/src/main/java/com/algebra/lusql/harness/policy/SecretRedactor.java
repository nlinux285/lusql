package com.algebra.lusql.harness.policy;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Removes secrets from text before it is written to a trace file or LOG.md. Every match is replaced
 * by [REDACTED]; all other text stays exactly as it was, including line breaks. Redaction is
 * idempotent: redacting twice gives the same as once.
 */
public final class SecretRedactor {

    static final String MARK = "[REDACTED]";

    private static final Pattern PRIVATE_KEY = Pattern.compile(
            "-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----.*?(?:-----END [A-Z0-9 ]*PRIVATE KEY-----|$)", Pattern.DOTALL);

    private static final Pattern TOKEN = Pattern.compile("(?<![A-Za-z0-9_])(?:"
            + "sk-[A-Za-z0-9_-]{16,}"
            + "|gh[pos]_[A-Za-z0-9]{20,}"
            + "|github_pat_[A-Za-z0-9_]{20,}"
            + "|AKIA[A-Z0-9]{16}"
            + "|xox[baprs]-[A-Za-z0-9-]{10,})");

    private static final Pattern BEARER = Pattern.compile("Bearer [A-Za-z0-9._~+/=-]{16,}");

    private static final Pattern KEY_VALUE = Pattern.compile("(?i)(?<![A-Za-z0-9_])"
            + "(password|passwd|pwd|secret|token|api_key|api-key|apikey|access_key|access-key)(?![A-Za-z0-9_])"
            + "([\"']? *[:=] *)"
            + "(?:\"([^\"\n]*)\"|'([^'\n]*)'|([^\\s,;\"']+))");

    private SecretRedactor() {
    }

    /** Returns the text with every secret replaced by [REDACTED]; null gives the empty string. */
    public static String redact(String text) {
        if (text == null) {
            return "";
        }
        String out = PRIVATE_KEY.matcher(text).replaceAll(MARK);
        out = TOKEN.matcher(out).replaceAll(MARK);
        out = BEARER.matcher(out).replaceAll("Bearer " + MARK);
        Matcher m = KEY_VALUE.matcher(out);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String value;
            if (m.group(3) != null) {
                value = "\"" + MARK + "\"";
            } else if (m.group(4) != null) {
                value = "'" + MARK + "'";
            } else {
                value = MARK;
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(m.group(1) + m.group(2) + value));
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
