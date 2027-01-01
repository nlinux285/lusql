package com.algebra.lusql.harness.memory;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * A small helper program that a test starts as a real second Java program (a child process).
 * It saves checkpoints so that the test can kill it with a real process kill while it works.
 * It takes exactly two arguments: the mode (slow, tight or finish) and the checkpoint folder path.
 */
public final class P3S5KillHelper {

    private static final String STAGE = "P9.S1";
    private static final List<String> TASKS = List.of("P9.S1.T1", "P9.S1.T2", "P9.S1.T3", "P9.S1.T4");
    private static final String PLAN_HASH = "plan-hash-1";
    private static final String FILE_NAME = "src/a.txt";
    private static final String FILE_HASH = "hash-1";
    private static final String SOURCE = "kill-helper";

    private P3S5KillHelper() {
    }

    /**
     * Runs the helper in the given mode on the given checkpoint folder.
     *
     * @param args the mode and the checkpoint folder path
     */
    public static void main(String[] args) {
        if (args.length != 2) {
            line("unknown mode");
            System.exit(3);
            return;
        }
        String mode = args[0];
        Path dir = Path.of(args[1]);
        try {
            switch (mode) {
                case "slow" -> slow(dir);
                case "tight" -> tight(dir);
                case "finish" -> finish(dir);
                default -> {
                    line("unknown mode");
                    System.exit(3);
                }
            }
        } catch (IOException e) {
            line("ERROR " + e.getMessage());
            System.exit(4);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            line("ERROR interrupted");
            System.exit(4);
        }
    }

    /** Saves the four tasks one after another with a pause between them. */
    private static void slow(Path dir) throws IOException, InterruptedException {
        CheckpointStore store = new CheckpointStore(dir);
        for (int n = 1; n <= 4; n++) {
            String task = STAGE + ".T" + n;
            store.save(checkpoint(task, "slow save " + n));
            line("SAVED " + task);
            if (n < 4) {
                Thread.sleep(1500);
            }
        }
        line("FINISHED");
    }

    /** Saves the first task again and again without any pause, forever. */
    private static void tight(Path dir) throws IOException {
        CheckpointStore store = new CheckpointStore(dir);
        long i = 1;
        while (true) {
            store.save(checkpoint(STAGE + ".T1", "round " + i));
            if (i % 50 == 0) {
                line("SAVED " + i);
            }
            i++;
        }
    }

    /** Asks the resume planner where to continue and saves the remaining tasks. */
    private static void finish(Path dir) throws IOException {
        CheckpointStore store = new CheckpointStore(dir);
        ResumePlanner.Resume resume = ResumePlanner.resume(store, STAGE, TASKS, PLAN_HASH,
                Map.of(FILE_NAME, FILE_HASH));
        String next = resume.nextTask();
        line("RESUME " + resume.kind() + " " + (next == null ? "null" : next));
        if (resume.kind() == ResumePlanner.Kind.FRESH || resume.kind() == ResumePlanner.Kind.CONTINUE) {
            int start = next == null ? 0 : TASKS.indexOf(next);
            if (start < 0) {
                start = 0;
            }
            for (int i = start; i < TASKS.size(); i++) {
                String task = TASKS.get(i);
                store.save(checkpoint(task, "finish save " + (i + 1)));
                line("SAVED " + task);
            }
            line("FINISHED");
            System.exit(0);
        } else {
            line("STOP " + resume.kind());
            System.exit(2);
        }
    }

    /** Builds a passing checkpoint for the given task with the given note. */
    private static Checkpoint checkpoint(String task, String note) {
        return new Checkpoint(STAGE, task, "pass", List.of(FILE_NAME), PLAN_HASH,
                Map.of(FILE_NAME, FILE_HASH), SOURCE, Instant.now(), note);
    }

    /** Prints one line and flushes it at once so the parent sees it. */
    private static void line(String text) {
        System.out.println(text);
        System.out.flush();
    }
}
