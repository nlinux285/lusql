package com.algebra.lusql.harness.review;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.harness.contract.ModelTier;
import com.algebra.lusql.harness.contract.StageContract;
import com.algebra.lusql.harness.gate.GateResult;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class P2S8ReviewerTest {

    @TempDir
    Path root;

    private static StageContract contract() {
        return new StageContract("P9.S1", "Make the toy code work.", "toy-agent", ModelTier.MID,
                List.of("src/**"), "toy interface", List.of(),
                "STAGE", "Everything else.", 3, 25);
    }

    private void file(String path, String content) throws IOException {
        Path target = root.resolve(path);
        Files.createDirectories(target.getParent());
        Files.writeString(target, content);
    }

    private String prompt(Set<String> written) throws IOException {
        Reviewer reviewer = new Reviewer(null, ModelTier.MID, root);
        GateResult gate = new GateResult(true, null, "", List.of("compile"));
        return reviewer.prompt(contract(), written, gate);
    }

    @Test
    void limitsHaveNewValues() {
        assertEquals(24_000, Reviewer.MAX_FILE_CHARS);
        assertEquals(90_000, Reviewer.MAX_TOTAL_CHARS);
    }

    @Test
    void fileOf20000CharsIsShownWhole() throws IOException {
        String marker = "MARKER_AT_END";
        String content = "x".repeat(20_000 - marker.length()) + marker;
        assertEquals(20_000, content.length());
        file("src/medium.txt", content);
        String text = prompt(new LinkedHashSet<>(List.of("src/medium.txt")));
        assertTrue(text.contains(marker), "the end of the file is shown");
        assertTrue(text.contains(content), "the whole file is shown");
        assertFalse(text.contains("[cut off]"), "the file is not cut");
    }

    @Test
    void fileOf30000CharsIsCutAtMaxFileChars() throws IOException {
        String tail = "TAIL_NOT_SHOWN";
        String head = "y".repeat(Reviewer.MAX_FILE_CHARS);
        String middle = "AFTER_LIMIT_" + "z".repeat(30_000 - Reviewer.MAX_FILE_CHARS - tail.length() - "AFTER_LIMIT_".length());
        String content = head + middle + tail;
        assertEquals(30_000, content.length());
        file("src/large.txt", content);
        String text = prompt(new LinkedHashSet<>(List.of("src/large.txt")));
        assertTrue(text.contains("[cut off]"), "the file is marked as cut");
        assertTrue(text.contains(head), "the first MAX_FILE_CHARS characters are shown");
        assertFalse(text.contains(tail), "the end of the file is not shown");
        assertFalse(text.contains("AFTER_LIMIT_"), "nothing after MAX_FILE_CHARS is shown");
    }

    @Test
    void severalLargeFilesStayWithinTotalLimit() throws IOException {
        Set<String> written = new LinkedHashSet<>();
        for (int i = 0; i < 6; i++) {
            String path = "src/big" + i + ".txt";
            file(path, String.valueOf((char) ('a' + i)).repeat(30_000));
            written.add(path);
        }
        file("src/zz_other.txt", "q".repeat(30_000));
        String text = prompt(written);
        assertTrue(text.length() < Reviewer.MAX_TOTAL_CHARS + 3000,
                "prompt length " + text.length() + " must stay below the total limit plus overhead");
        assertTrue(text.contains("not shown: size limit reached"), "files over the total limit are left out");
        assertTrue(text.contains("[cut off]"), "large files are cut");
    }
}
