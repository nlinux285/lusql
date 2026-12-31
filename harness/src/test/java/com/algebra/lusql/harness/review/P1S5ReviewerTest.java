package com.algebra.lusql.harness.review;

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

class P1S5ReviewerTest {

    @TempDir
    Path root;

    private static StageContract contract() {
        return new StageContract("P9.S1", "Make the toy code work.", "toy-agent", ModelTier.MID,
                List.of("src/**", "build/**", ".gradle/**", "node_modules/**"), "toy interface", List.of(),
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
    void showsFileFromEarlierRunThatMatchesAllowedFiles() throws IOException {
        file("src/new.txt", "MARK_NEW");
        file("src/old.txt", "MARK_OLD");
        file("other/outside.txt", "MARK_OUTSIDE");
        String text = prompt(new LinkedHashSet<>(List.of("src/new.txt")));
        assertTrue(text.contains("src/old.txt"));
        assertTrue(text.contains("MARK_OLD"));
        assertTrue(text.contains("MARK_NEW"));
        assertFalse(text.contains("MARK_OUTSIDE"));
    }

    @Test
    void filesWrittenComeFirstInGivenOrderThenOthers() throws IOException {
        file("src/z.txt", "MARK_Z");
        file("src/b.txt", "MARK_B");
        file("src/a.txt", "MARK_A");
        Set<String> written = new LinkedHashSet<>();
        written.add("src/z.txt");
        written.add("src/b.txt");
        String text = prompt(written);
        int z = text.indexOf("MARK_Z");
        int b = text.indexOf("MARK_B");
        int a = text.indexOf("MARK_A");
        assertTrue(z >= 0 && b >= 0 && a >= 0, text);
        assertTrue(z < b, "written files keep the given order");
        assertTrue(b < a, "written files come before the others");
        assertTrue(text.indexOf("MARK_Z") == text.lastIndexOf("MARK_Z"), "no file twice");
    }

    @Test
    void buildOutputFoldersAreNotListed() throws IOException {
        file("src/keep.txt", "MARK_KEEP");
        file("build/generated.txt", "MARK_BUILD");
        file(".gradle/cache.txt", "MARK_GRADLE");
        file("node_modules/pkg.txt", "MARK_NODE");
        String text = prompt(new LinkedHashSet<>());
        assertTrue(text.contains("MARK_KEEP"));
        assertFalse(text.contains("MARK_BUILD"));
        assertFalse(text.contains("MARK_GRADLE"));
        assertFalse(text.contains("MARK_NODE"));
        assertFalse(text.contains("build/generated.txt"));
    }
}
