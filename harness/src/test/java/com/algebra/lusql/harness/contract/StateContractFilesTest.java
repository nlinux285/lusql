package com.algebra.lusql.harness.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** The real Stage forms in the project's contracts/ folder are valid and form the Phase 1 chain. */
class StateContractFilesTest {

    // Gradle runs these tests with the harness folder as working directory, so the project root is "..".
    private static final Path CONTRACTS = Path.of("..", "contracts");

    @Test
    void everyContractFileIsValidAndNamedAfterItsStage() throws IOException {
        List<Path> files;
        try (Stream<Path> listing = Files.list(CONTRACTS)) {
            files = listing.filter(p -> p.getFileName().toString().endsWith(".json")).sorted().toList();
        }
        assertFalse(files.isEmpty(), "no contract files found in " + CONTRACTS.toAbsolutePath());
        for (Path file : files) {
            StageContract form = StageContract.load(file);
            assertEquals(form.id() + ".json", file.getFileName().toString());
        }
    }

    @Test
    void thePhaseOneStagesFormAChainStartingAfterPhaseZero() throws IOException {
        StageContract s1 = StageContract.load(CONTRACTS.resolve("P1.S1.json"));
        StageContract s2 = StageContract.load(CONTRACTS.resolve("P1.S2.json"));
        StageContract s3 = StageContract.load(CONTRACTS.resolve("P1.S3.json"));
        StageContract s4 = StageContract.load(CONTRACTS.resolve("P1.S4.json"));
        assertEquals(List.of("P0.S3"), s1.dependsOn());
        assertEquals(List.of("P1.S1"), s2.dependsOn());
        assertEquals(List.of("P1.S2"), s3.dependsOn());
        assertEquals(List.of("P1.S3"), s4.dependsOn());
    }
}
