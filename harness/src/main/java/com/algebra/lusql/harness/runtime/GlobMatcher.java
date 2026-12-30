package com.algebra.lusql.harness.runtime;

import java.util.regex.Pattern;

/**
 * Matches relative paths with forward slashes against simple patterns: {@code *} is any text inside
 * one folder level, {@code **} is any text across folders, {@code ?} is one character. Matching is
 * case sensitive, on purpose (stricter than Windows).
 */
public final class GlobMatcher {

    private GlobMatcher() {
    }

    public static boolean matches(String glob, String path) {
        return compile(glob).matcher(path).matches();
    }

    private static Pattern compile(String glob) {
        StringBuilder regex = new StringBuilder();
        int i = 0;
        while (i < glob.length()) {
            char c = glob.charAt(i);
            if (c == '*') {
                if (i + 1 < glob.length() && glob.charAt(i + 1) == '*') {
                    if (i + 2 < glob.length() && glob.charAt(i + 2) == '/') {
                        regex.append("(?:.*/)?");
                        i += 3;
                    } else {
                        regex.append(".*");
                        i += 2;
                    }
                } else {
                    regex.append("[^/]*");
                    i++;
                }
            } else if (c == '?') {
                regex.append("[^/]");
                i++;
            } else {
                regex.append(Pattern.quote(String.valueOf(c)));
                i++;
            }
        }
        return Pattern.compile(regex.toString());
    }
}
