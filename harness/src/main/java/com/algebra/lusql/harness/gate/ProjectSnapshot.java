package com.algebra.lusql.harness.gate;

import com.algebra.lusql.harness.io.Sha256;
import com.algebra.lusql.harness.runtime.GlobMatcher;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * One fingerprint for the whole state of the files a Stage may write. Two equal fingerprints mean
 * the code is word for word the same, which is how the bounded fix notices an attempt that is "not
 * different" from an earlier one.
 */
final class ProjectSnapshot {

    private ProjectSnapshot() {
    }

    static String hash(Path root, List<String> allowedPatterns) throws IOException {
        StringBuilder listing = new StringBuilder();
        for (String relative : ProjectScan.files(root)) {
            if (allowedPatterns.stream().anyMatch(glob -> GlobMatcher.matches(glob, relative))) {
                listing.append(relative).append('\0')
                        .append(Sha256.hex(Files.readAllBytes(root.resolve(relative)))).append('\n');
            }
        }
        return Sha256.hex(listing.toString().getBytes(StandardCharsets.UTF_8));
    }
}
