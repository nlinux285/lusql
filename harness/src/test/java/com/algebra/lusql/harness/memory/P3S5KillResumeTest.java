package com.algebra.lusql.harness.memory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Proves that checkpoint saving and resuming survive a real process kill.
 * Each test starts P3S5KillHelper as a separate Java program, kills it with
 * destroyForcibly and then checks the files on disk and the resume planner.
 */
public class P3S5KillResumeTest {

    private static final String STAGE = "P9.S1";
    private static final List<String> TASKS = List.of("P9.S1.T1", "P9.S1.T2", "P9.S1.T3", "P9.S1.T4");
    private static final String PLAN_HASH = "plan-hash-1";
    private static final String FILE = "src/a.txt";
    private static final String FILE_HASH = "hash-1";

    @TempDir
    Path tempDir;

    /** Starts the helper program as a real child process with the given mode and folder. */
    private static Process startChild(String mode, Path dir) throws Exception {
        boolean windows = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win");
        Path java = Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java");
        String classpath = String.join(File.pathSeparator,
                codeLocation(P3S5KillHelper.class),
                codeLocation(CheckpointStore.class),
                codeLocation(com.google.gson.Gson.class));
        ProcessBuilder builder = new ProcessBuilder(List.of(java.toString(), "-cp", classpath,
                "com.algebra.lusql.harness.memory.P3S5KillHelper", mode, dir.toString()));
        builder.redirectErrorStream(true);
        Process child = builder.start();
        startWatchdog(child);
        return child;
    }

    /** Returns the file system location of the code that contains the given class. */
    private static String codeLocation(Class<?> type) throws Exception {
        return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
    }

    /** Starts a daemon thread that kills the child after 90 seconds so a hung child never blocks the build. */
    private static void startWatchdog(Process child) {
        Thread watchdog = new Thread(() -> {
            try {
                if (!child.waitFor(90, TimeUnit.SECONDS)) {
                    child.destroyForcibly();
                }
            } catch (InterruptedException e) {
                child.destroyForcibly();
            }
        }, "p3s5-watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
    }

    /** Returns a line reader for the output of the child. */
    private static BufferedReader readerOf(Process child) {
        return new BufferedReader(new InputStreamReader(child.getInputStream(), StandardCharsets.UTF_8));
    }

    /** Reads lines until one starts with the wanted prefix and returns it, or returns null when the output ends. */
    private static String readUntil(BufferedReader reader, StringBuilder all, String prefixWanted) throws IOException {
        String line;
        while ((line = reader.readLine()) != null) {
            all.append(line).append('\n');
            if (line.startsWith(prefixWanted)) {
                return line;
            }
        }
        return null;
    }

    /** Reads all remaining output lines into the collected text. */
    private static void readAll(BufferedReader reader, StringBuilder all) throws IOException {
        String line;
        while ((line = reader.readLine()) != null) {
            all.append(line).append('\n');
        }
    }

    /** Returns the sorted names of all files in the folder. */
    private static List<String> fileNames(Path dir) throws IOException {
        try (Stream<Path> files = Files.list(dir)) {
            return files.map(p -> p.getFileName().toString()).sorted().toList();
        }
    }

    /** Asks the resume planner about the stage with the given plan hash and file hashes. */
    private static ResumePlanner.Resume plan(CheckpointStore store, String planHash, Map<String, String> hashes)
            throws IOException {
        return ResumePlanner.resume(store, STAGE, TASKS, planHash, hashes);
    }

    /** Runs a finish child on the folder to its end and returns its whole output. */
    private static String runFinishChild(Path dir) throws Exception {
        Process child = startChild("finish", dir);
        StringBuilder all = new StringBuilder();
        try (BufferedReader reader = readerOf(child)) {
            readAll(reader, all);
        }
        assertEquals(0, child.waitFor(), "finish child output: " + all);
        return all.toString();
    }

    /**
     * Starts a slow child, kills it right after its second save and checks that exactly
     * two good checkpoints are left and the planner continues at the third task.
     */
    private Path killSlowChildAfterSecondSave(String name) throws Exception {
        Path dir = Files.createDirectories(tempDir.resolve(name));
        Process child = startChild("slow", dir);
        StringBuilder all = new StringBuilder();
        BufferedReader reader = readerOf(child);
        String line = readUntil(reader, all, "SAVED P9.S1.T2");
        assertNotNull(line, "the slow child never reported the second save: " + all);
        child.destroyForcibly();
        child.waitFor();
        try {
            reader.close();
        } catch (IOException ignored) {
            // the pipe of a killed child may already be gone
        }
        assertFalse(child.isAlive());
        assertNotEquals(0, child.exitValue());
        assertFalse(all.toString().contains("FINISHED"), "output: " + all);

        CheckpointStore store = new CheckpointStore(dir);
        Optional<Checkpoint> t1 = store.load("P9.S1.T1");
        Optional<Checkpoint> t2 = store.load("P9.S1.T2");
        assertTrue(t1.isPresent());
        assertTrue(t2.isPresent());
        assertEquals("pass", t1.get().testResult());
        assertEquals("pass", t2.get().testResult());
        assertTrue(store.load("P9.S1.T3").isEmpty());
        assertTrue(store.load("P9.S1.T4").isEmpty());
        assertEquals(2, store.loadStage(STAGE).size());
        for (String fileName : fileNames(dir)) {
            assertFalse(fileName.endsWith(".tmp"), "left over temporary file: " + fileName);
        }

        ResumePlanner.Resume resume = plan(store, PLAN_HASH, Map.of(FILE, FILE_HASH));
        assertEquals(ResumePlanner.Kind.CONTINUE, resume.kind(), "problems: " + resume.problems());
        assertEquals("P9.S1.T3", resume.nextTask());
        return dir;
    }

    /** A kill after the second save leaves exactly two good checkpoints. */
    @Test
    void killAfterTheSecondSaveLeavesTwoGoodCheckpoints() throws Exception {
        killSlowChildAfterSecondSave("killed");
    }

    /** A second real program resumes after the kill and finishes the remaining tasks. */
    @Test
    void aRealSecondProgramFinishesTheWork() throws Exception {
        Path dir = killSlowChildAfterSecondSave("resumed");
        String output = runFinishChild(dir);
        assertTrue(output.contains("RESUME CONTINUE P9.S1.T3"), "output: " + output);
        assertTrue(output.contains("FINISHED"), "output: " + output);

        CheckpointStore store = new CheckpointStore(dir);
        assertEquals(ResumePlanner.Kind.COMPLETE, plan(store, PLAN_HASH, Map.of(FILE, FILE_HASH)).kind());
        List<String> tasks = store.loadStage(STAGE).stream().map(Checkpoint::task).toList();
        assertEquals(TASKS, tasks);
    }

    /** A finish child on an empty folder starts fresh and saves all four tasks. */
    @Test
    void aFinishChildOnAnEmptyFolderStartsFresh() throws Exception {
        Path dir = Files.createDirectories(tempDir.resolve("empty"));
        String output = runFinishChild(dir);
        assertTrue(output.contains("RESUME FRESH P9.S1.T1"), "output: " + output);
        assertTrue(output.contains("FINISHED"), "output: " + output);
        assertEquals(4, new CheckpointStore(dir).loadStage(STAGE).size());
    }

    /** Checkpoints left by the kill are reported as stale when the plan or a file has changed. */
    @Test
    void staleCheckpointsAfterTheKillAreRefusedWithAMessage() throws Exception {
        Path dir = killSlowChildAfterSecondSave("stale");
        CheckpointStore store = new CheckpointStore(dir);

        ResumePlanner.Resume changedFile = plan(store, PLAN_HASH, Map.of(FILE, "hash-2"));
        assertEquals(ResumePlanner.Kind.STALE, changedFile.kind());
        assertNull(changedFile.nextTask());
        assertTrue(changedFile.problems().stream()
                .anyMatch(p -> p.contains("src/a.txt has changed since the checkpoint")),
                "problems: " + changedFile.problems());

        ResumePlanner.Resume otherPlan = plan(store, "plan-hash-2", Map.of(FILE, FILE_HASH));
        assertEquals(ResumePlanner.Kind.STALE, otherPlan.kind());
        assertTrue(otherPlan.problems().stream().anyMatch(p -> p.contains("another plan")),
                "problems: " + otherPlan.problems());

        ResumePlanner.Resume missingFile = plan(store, PLAN_HASH, Map.of());
        assertEquals(ResumePlanner.Kind.STALE, missingFile.kind());
        assertTrue(missingFile.problems().stream().anyMatch(p -> p.contains("is missing now")),
                "problems: " + missingFile.problems());
    }

    /** Killing a child that saves as fast as it can never leaves a torn checkpoint file. */
    @Test
    void killingWhileSavingAsFastAsPossibleNeverLeavesABrokenFile() throws Exception {
        Set<String> allowed = Set.of("P9.S1.T1.json", "P9.S1.T1.json.tmp");
        for (int round = 1; round <= 3; round++) {
            Path dir = Files.createDirectories(tempDir.resolve("tight-" + round));
            Process child = startChild("tight", dir);
            StringBuilder all = new StringBuilder();
            BufferedReader reader = readerOf(child);
            assertNotNull(readUntil(reader, all, "SAVED "), "output: " + all);
            assertNotNull(readUntil(reader, all, "SAVED "), "output: " + all);
            child.destroyForcibly();
            child.waitFor();
            try {
                reader.close();
            } catch (IOException ignored) {
                // the pipe of a killed child may already be gone
            }
            assertFalse(child.isAlive());

            CheckpointStore store = new CheckpointStore(dir);
            Optional<Checkpoint> loaded = store.load("P9.S1.T1");
            assertTrue(loaded.isPresent());
            assertEquals("pass", loaded.get().testResult());
            assertTrue(loaded.get().note().startsWith("round "), "note: " + loaded.get().note());
            assertEquals(1, store.loadStage(STAGE).size());
            List<String> names = fileNames(dir);
            assertTrue(names.contains("P9.S1.T1.json"), "files: " + names);
            for (String name : names) {
                assertTrue(allowed.contains(name), "unexpected file: " + name);
            }
        }
    }

    /** A checkpoint file cut off in the middle is reported as a conflict instead of crashing. */
    @Test
    void aBrokenCheckpointFileIsReportedAsConflictNotCrash() throws Exception {
        Path dir = Files.createDirectories(tempDir.resolve("broken"));
        Files.writeString(dir.resolve("P9.S1.T1.json"), "{\"version\":1,\"stage\":\"P9.S1", StandardCharsets.UTF_8);
        ResumePlanner.Resume resume = plan(new CheckpointStore(dir), PLAN_HASH, Map.of(FILE, FILE_HASH));
        assertEquals(ResumePlanner.Kind.CONFLICT, resume.kind());
        assertFalse(resume.problems().isEmpty());
    }
}
