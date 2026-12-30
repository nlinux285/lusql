package com.algebra.lusql.harness.plan;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** P1.S1.T2: PLAN.md statuses are read and changed one row at a time. */
class StatePlanFileTest {

    private static final String PLAN = String.join("\n",
            "# Plan",
            "",
            "Some text with a | pipe in it.",
            "",
            "| ID | Task | Resources | Status |",
            "|----|------|-----------|--------|",
            "| P1.S1.T1 | First | a | todo |",
            "| P1.S1.T2 | Second | b | in progress |",
            "| P1.S1.T3 | Third | c | done |",
            "| P1.S1.T4 | Fourth | d | blocked |",
            "| P1.S2.T1 | Other stage | e | todo |",
            "",
            "```",
            "| P9.S9.T9 | Example in a code fence | x | nonsense |",
            "```",
            "",
            "End of file",
            "");

    private static Path write(Path dir, String text) throws IOException {
        Path file = dir.resolve("PLAN.md");
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
        return file;
    }

    private static String read(Path file) throws IOException {
        return Files.readString(file, StandardCharsets.UTF_8);
    }

    @Test
    void allFourStatusesAreRead(@TempDir Path dir) throws IOException {
        PlanFile plan = new PlanFile(write(dir, PLAN));
        assertEquals(Status.TODO, plan.taskStatus("P1.S1.T1"));
        assertEquals(Status.IN_PROGRESS, plan.taskStatus("P1.S1.T2"));
        assertEquals(Status.DONE, plan.taskStatus("P1.S1.T3"));
        assertEquals(Status.BLOCKED, plan.taskStatus("P1.S1.T4"));
    }

    @Test
    void aNoteInBracketsAfterTheStatusIsAccepted(@TempDir Path dir) throws IOException {
        String text = "| P1.S1.T1 | x | y | in progress (waiting for you) |\n"
                + "| P1.S1.T2 | x | y | DONE |\n";
        PlanFile plan = new PlanFile(write(dir, text));
        assertEquals(Status.IN_PROGRESS, plan.taskStatus("P1.S1.T1"));
        assertEquals(Status.DONE, plan.taskStatus("P1.S1.T2"));
    }

    @Test
    void anUnknownTaskIsAnError(@TempDir Path dir) throws IOException {
        PlanFile plan = new PlanFile(write(dir, PLAN));
        PlanException error = assertThrows(PlanException.class, () -> plan.taskStatus("P1.S1.T9"));
        assertTrue(error.getMessage().contains("P1.S1.T9"));
        assertThrows(PlanException.class, () -> plan.setTaskStatus("P1.S1.T9", Status.DONE));
    }

    @ParameterizedTest
    @ValueSource(strings = {"P1.S1", "T1", "", "p1.s1.t1", "P1.S1.T"})
    void aValueThatIsNotATaskIdIsRejected(String id, @TempDir Path dir) throws IOException {
        PlanFile plan = new PlanFile(write(dir, PLAN));
        assertThrows(IllegalArgumentException.class, () -> plan.taskStatus(id));
        assertThrows(IllegalArgumentException.class, () -> plan.setTaskStatus(id, Status.DONE));
    }

    @Test
    void aNullTaskIdIsRejected(@TempDir Path dir) throws IOException {
        PlanFile plan = new PlanFile(write(dir, PLAN));
        assertThrows(IllegalArgumentException.class, () -> plan.taskStatus(null));
    }

    @Test
    void anUnknownStatusIsAnErrorOnlyWhenThatRowIsUsedOrTheWholePlanIsChecked(@TempDir Path dir)
            throws IOException {
        String text = "| P1.S1.T1 | x | y | finished |\n| P1.S1.T2 | x | y | todo |\n";
        PlanFile plan = new PlanFile(write(dir, text));
        assertEquals(Status.TODO, plan.taskStatus("P1.S1.T2"));
        PlanException error = assertThrows(PlanException.class, () -> plan.taskStatus("P1.S1.T1"));
        assertTrue(error.getMessage().contains("finished"));
        assertThrows(PlanException.class, plan::checkAll);
        assertThrows(PlanException.class, () -> plan.setTaskStatus("P1.S1.T1", Status.DONE));
    }

    @Test
    void aDuplicatedTaskIdIsAnError(@TempDir Path dir) throws IOException {
        String text = "| P1.S1.T1 | x | y | todo |\n| P1.S1.T1 | again | y | done |\n";
        PlanFile plan = new PlanFile(write(dir, text));
        assertThrows(PlanException.class, () -> plan.taskStatus("P1.S1.T1"));
        assertThrows(PlanException.class, () -> plan.setTaskStatus("P1.S1.T1", Status.DONE));
        assertThrows(PlanException.class, plan::checkAll);
        assertThrows(PlanException.class, () -> plan.stageStatus("P1.S1"));
    }

    @Test
    void aRowWithoutAStatusColumnIsAnError(@TempDir Path dir) throws IOException {
        PlanFile plan = new PlanFile(write(dir, "| P1.S1.T1 | only two cells |\n"));
        assertThrows(PlanException.class, plan::checkAll);
        assertThrows(PlanException.class, () -> plan.taskStatus("P1.S1.T1"));
    }

    @Test
    void aStageIdIsNotATaskRow(@TempDir Path dir) throws IOException {
        String text = "| ID | Stage | Goal |\n| P1.S1 | Name | Goal text |\n| P1.S1.T1 | x | y | todo |\n";
        PlanFile plan = new PlanFile(write(dir, text));
        assertEquals(List.of("P1.S1.T1"), plan.taskIds());
        assertDoesNotThrow(plan::checkAll);
    }

    @Test
    void stageStatusIsWorkedOutFromItsTasks(@TempDir Path dir) throws IOException {
        PlanFile plan = new PlanFile(write(dir, PLAN));
        assertEquals(Status.BLOCKED, plan.stageStatus("P1.S1")); // one task is blocked
        assertEquals(Status.TODO, plan.stageStatus("P1.S2")); // all todo
        plan.setTaskStatus("P1.S1.T4", Status.DONE);
        assertEquals(Status.IN_PROGRESS, plan.stageStatus("P1.S1")); // mixed, none blocked
        plan.setTaskStatus("P1.S1.T1", Status.DONE);
        plan.setTaskStatus("P1.S1.T2", Status.DONE);
        assertEquals(Status.DONE, plan.stageStatus("P1.S1")); // all done
    }

    @Test
    void aStageWithoutTasksIsAnError(@TempDir Path dir) throws IOException {
        PlanFile plan = new PlanFile(write(dir, PLAN));
        assertThrows(PlanException.class, () -> plan.stageStatus("P7.S7"));
        assertThrows(IllegalArgumentException.class, () -> plan.stageStatus("P1.S1.T1"));
        assertThrows(IllegalArgumentException.class, () -> plan.stageStatus(null));
    }

    @Test
    void stageOneDoesNotCountTasksOfStageTen(@TempDir Path dir) throws IOException {
        String text = "| P1.S1.T1 | x | y | done |\n| P1.S10.T1 | x | y | todo |\n";
        PlanFile plan = new PlanFile(write(dir, text));
        assertEquals(Status.DONE, plan.stageStatus("P1.S1"));
        assertEquals(Status.TODO, plan.stageStatus("P1.S10"));
    }

    @Test
    void changingOneStatusChangesOnlyThatRow(@TempDir Path dir) throws IOException {
        Path file = write(dir, PLAN);
        PlanFile plan = new PlanFile(file);
        plan.setTaskStatus("P1.S1.T1", Status.DONE);

        String[] before = PLAN.split("\n", -1);
        String[] after = read(file).split("\n", -1);
        assertEquals(before.length, after.length);
        int changed = 0;
        for (int i = 0; i < before.length; i++) {
            if (!before[i].equals(after[i])) {
                changed++;
                assertEquals("| P1.S1.T1 | First | a | todo |", before[i]);
                assertEquals("| P1.S1.T1 | First | a | done |", after[i]);
            }
        }
        assertEquals(1, changed);
        assertEquals(Status.DONE, plan.taskStatus("P1.S1.T1"));
    }

    @Test
    void everyStatusCanBeWrittenAndReadBack(@TempDir Path dir) throws IOException {
        PlanFile plan = new PlanFile(write(dir, PLAN));
        for (Status status : Status.values()) {
            plan.setTaskStatus("P1.S1.T2", status);
            assertEquals(status, plan.taskStatus("P1.S1.T2"));
        }
    }

    @Test
    void aNoteAfterTheOldStatusIsReplaced(@TempDir Path dir) throws IOException {
        Path file = write(dir, "| P1.S1.T1 | x | y | in progress (waiting) |\n");
        new PlanFile(file).setTaskStatus("P1.S1.T1", Status.DONE);
        assertEquals("| P1.S1.T1 | x | y | done |\n", read(file));
    }

    @Test
    void windowsLineEndingsAndMissingFinalNewlineSurvive(@TempDir Path dir) throws IOException {
        String text = "# T\r\n| P1.S1.T1 | x | y | todo |\r\n| P1.S1.T2 | x | y | todo |";
        Path file = write(dir, text);
        new PlanFile(file).setTaskStatus("P1.S1.T2", Status.DONE);
        assertEquals("# T\r\n| P1.S1.T1 | x | y | todo |\r\n| P1.S1.T2 | x | y | done |", read(file));
        new PlanFile(file).setTaskStatus("P1.S1.T1", Status.DONE);
        assertEquals("# T\r\n| P1.S1.T1 | x | y | done |\r\n| P1.S1.T2 | x | y | done |", read(file));
    }

    @Test
    void nonAsciiTextElsewhereInTheFileSurvives(@TempDir Path dir) throws IOException {
        String text = "caf\u00e9 \u2013 \u00fcber\n| P1.S1.T1 | na\u00efve | y | todo |\n";
        Path file = write(dir, text);
        new PlanFile(file).setTaskStatus("P1.S1.T1", Status.DONE);
        assertEquals("caf\u00e9 \u2013 \u00fcber\n| P1.S1.T1 | na\u00efve | y | done |\n", read(file));
    }

    @Test
    void settingTheSameStatusDoesNotTouchTheFile(@TempDir Path dir) throws IOException {
        Path file = write(dir, PLAN);
        FileTime old = FileTime.fromMillis(1_000_000_000_000L);
        Files.setLastModifiedTime(file, old);
        byte[] before = Files.readAllBytes(file);
        new PlanFile(file).setTaskStatus("P1.S1.T1", Status.TODO);
        assertArrayEquals(before, Files.readAllBytes(file));
        assertEquals(old, Files.getLastModifiedTime(file));
    }

    @Test
    void tableRowsInsideCodeFencesAreIgnored(@TempDir Path dir) throws IOException {
        PlanFile plan = new PlanFile(write(dir, PLAN));
        assertFalse(plan.taskIds().contains("P9.S9.T9"));
        assertDoesNotThrow(plan::checkAll); // the "nonsense" status in the fence is not an error
        assertThrows(PlanException.class, () -> plan.taskStatus("P9.S9.T9"));
    }

    @Test
    void taskIdsComeBackInFileOrderAndTrackIdsWork(@TempDir Path dir) throws IOException {
        String text = "| P2.S1.T2 | x | y | todo |\n| P10.A1.T4 | x | y | done |\n| P1.S1.T1 | x | y | todo |\n";
        PlanFile plan = new PlanFile(write(dir, text));
        assertEquals(List.of("P2.S1.T2", "P10.A1.T4", "P1.S1.T1"), plan.taskIds());
        assertEquals(Status.DONE, plan.taskStatus("P10.A1.T4"));
        assertEquals(Status.DONE, plan.stageStatus("P10.A1"));
    }

    @Test
    void aMissingFileFails(@TempDir Path dir) {
        PlanFile plan = new PlanFile(dir.resolve("none.md"));
        assertThrows(NoSuchFileException.class, () -> plan.taskStatus("P1.S1.T1"));
        assertThrows(NoSuchFileException.class, plan::checkAll);
    }

    @Test
    void noTemporaryFileIsLeftBehind(@TempDir Path dir) throws IOException {
        Path file = write(dir, PLAN);
        new PlanFile(file).setTaskStatus("P1.S1.T1", Status.DONE);
        try (Stream<Path> listing = Files.list(dir)) {
            assertEquals(List.of("PLAN.md"), listing.map(p -> p.getFileName().toString()).toList());
        }
    }

    @Test
    void parseCellRecognisesOnlyTheFourWords() {
        assertEquals(Optional.of(Status.TODO), Status.parseCell(" todo "));
        assertEquals(Optional.of(Status.IN_PROGRESS), Status.parseCell("In Progress"));
        assertEquals(Optional.empty(), Status.parseCell(""));
        assertEquals(Optional.empty(), Status.parseCell("to do"));
        assertEquals(Optional.empty(), Status.parseCell("done!"));
        assertEquals(Optional.empty(), Status.parseCell("donee (x)"));
        assertTrue(Arrays.stream(Status.values()).allMatch(s -> Status.parseCell(s.label()).equals(Optional.of(s))));
    }

    @Test
    void theRealPlanIsReadable() throws IOException {
        PlanFile plan = new PlanFile(Path.of("..", "PLAN.md"));
        assertDoesNotThrow(plan::checkAll);
        assertTrue(plan.taskIds().size() > 100, "expected more than 100 tasks, got " + plan.taskIds().size());
        assertEquals(Status.DONE, plan.taskStatus("P0.S1.T1"));
        assertEquals(Status.DONE, plan.stageStatus("P0.S3"));
    }
}
