package com.algebra.lusql.harness.gate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.harness.runtime.RunOutcome;
import com.algebra.lusql.harness.runtime.StopRunException;
import com.algebra.lusql.harness.runtime.TestRunner;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** P1.S3.T4: the test lock. An edited, deleted or disabled test stops the run; an added test is allowed and locked. */
class GateTestLockTest {

    @TempDir
    Path root;

    TestLock lock = TestLock.standard();

    private void put(String relative, String text) throws IOException {
        Path file = root.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }

    @BeforeEach
    void setUp() throws IOException {
        put("src/test/AlphaTest.java", "@Test void a() { assertEquals(1, 1); }");
        put("src/test/sub/BetaTest.java", "@Test void b() { }");
        put("harness/src/test/GammaTest.java", "@Test void c() { }");
        put("src/main/Code.java", "class Code {}");
        put("build.gradle", "plugins { id 'java' }");
        put("harness/build.gradle", "plugins { id 'java' }");
        put("README.md", "hello");
    }

    @Test
    void testFilesAndBuildScriptsAreFingerprintedButOrdinaryFilesAreNot() throws IOException {
        Map<String, String> locked = lock.fingerprints(root);
        assertEquals(List.of("build.gradle", "harness/build.gradle", "harness/src/test/GammaTest.java",
                "src/test/AlphaTest.java", "src/test/sub/BetaTest.java"), List.copyOf(locked.keySet()));
        locked.values().forEach(hash -> assertTrue(hash.matches("[0-9a-f]{64}")));
    }

    @Test
    void anUnchangedProjectHasNoViolation() throws IOException {
        TestLock.Report report = lock.check(root, lock.fingerprints(root));
        assertFalse(report.violated());
        assertEquals("", report.describe());
        assertTrue(report.added().isEmpty());
    }

    @Test
    void changingOrdinaryCodeIsNotAViolation() throws IOException {
        Map<String, String> locked = lock.fingerprints(root);
        put("src/main/Code.java", "class Code { int changed; }");
        put("README.md", "changed");
        assertFalse(lock.check(root, locked).violated());
    }

    @Test
    void aSingleEditedCharacterInATestIsDetected() throws IOException {
        Map<String, String> locked = lock.fingerprints(root);
        put("src/test/AlphaTest.java", "@Test void a() { assertEquals(1, 2); }");
        TestLock.Report report = lock.check(root, locked);
        assertTrue(report.violated());
        assertEquals(List.of("src/test/AlphaTest.java"), report.modified());
        assertTrue(report.describe().contains("edited: src/test/AlphaTest.java"));
    }

    @Test
    void aDeletedTestIsDetected() throws IOException {
        Map<String, String> locked = lock.fingerprints(root);
        Files.delete(root.resolve("src/test/sub/BetaTest.java"));
        TestLock.Report report = lock.check(root, locked);
        assertTrue(report.violated());
        assertEquals(List.of("src/test/sub/BetaTest.java"), report.deleted());
        assertTrue(report.describe().contains("deleted: src/test/sub/BetaTest.java"));
    }

    @Test
    void aDeletedTestMethodInsideAFileIsDetected() throws IOException {
        Map<String, String> locked = lock.fingerprints(root);
        put("src/test/AlphaTest.java", "");
        assertTrue(lock.check(root, locked).violated());
    }

    @Test
    void aDisabledTestIsDetected() throws IOException {
        Map<String, String> locked = lock.fingerprints(root);
        put("src/test/AlphaTest.java", "@Disabled @Test void a() { assertEquals(1, 1); }");
        assertTrue(lock.check(root, locked).violated());
    }

    @ParameterizedTest
    @ValueSource(strings = {"build.gradle", "harness/build.gradle"})
    void aBuildScriptThatCouldSkipTestsIsLockedToo(String script) throws IOException {
        Map<String, String> locked = lock.fingerprints(root);
        put(script, "test { enabled = false }");
        assertTrue(lock.check(root, locked).violated());
    }

    @Test
    void anAddedTestFileIsNotAViolationAndIsReported() throws IOException {
        Map<String, String> locked = lock.fingerprints(root);
        put("src/test/NewTest.java", "@Test void n() { }");
        TestLock.Report report = lock.check(root, locked);
        assertFalse(report.violated());
        assertEquals(List.of("src/test/NewTest.java"), report.added());
    }

    @Test
    void bothEditedAndDeletedFilesAreNamedTogether() throws IOException {
        Map<String, String> locked = lock.fingerprints(root);
        put("src/test/AlphaTest.java", "changed");
        Files.delete(root.resolve("harness/src/test/GammaTest.java"));
        String text = lock.check(root, locked).describe();
        assertTrue(text.contains("edited: src/test/AlphaTest.java"));
        assertTrue(text.contains("deleted: harness/src/test/GammaTest.java"));
    }

    @Test
    void buildOutputAndGitFoldersAreIgnored() throws IOException {
        Map<String, String> locked = lock.fingerprints(root);
        put("build/classes/x/src/test/Fake.java", "x");
        put(".git/src/test/Fake2.java", "x");
        put("harness/build/tmp/build.gradle", "x");
        assertEquals(locked, lock.fingerprints(root));
    }

    // ---- the guard ----

    @Test
    void theGuardStaysQuietWhenNothingChanged() throws IOException {
        List<Map<String, String>> saved = new ArrayList<>();
        TestLockGuard guard = new TestLockGuard(lock, root, lock.fingerprints(root), saved::add);
        guard.verify();
        assertTrue(saved.isEmpty());
    }

    @Test
    void theGuardStopsTheRunWithTheLockOutcomeWhenALockedFileChanged() throws IOException {
        TestLockGuard guard = new TestLockGuard(lock, root, lock.fingerprints(root), m -> { });
        put("src/test/AlphaTest.java", "changed");
        StopRunException stop = assertThrows(StopRunException.class, guard::verify);
        assertEquals(RunOutcome.TEST_LOCK_VIOLATED, stop.outcome());
        assertTrue(stop.getMessage().contains("src/test/AlphaTest.java"));
    }

    @Test
    void theGuardLocksAddedFilesAndTellsTheListener() throws IOException {
        List<Map<String, String>> saved = new ArrayList<>();
        TestLockGuard guard = new TestLockGuard(lock, root, lock.fingerprints(root), saved::add);
        put("src/test/NewTest.java", "@Test void n() { }");
        guard.verify();
        assertEquals(1, saved.size());
        assertTrue(saved.get(0).containsKey("src/test/NewTest.java"));
        assertTrue(guard.locked().containsKey("src/test/NewTest.java"));

        // From now on the new file is locked like any other.
        put("src/test/NewTest.java", "@Disabled @Test void n() { }");
        assertThrows(StopRunException.class, guard::verify);
    }

    @Test
    void aGuardReportsAnAddedFileOnlyOnce() throws IOException {
        List<Map<String, String>> saved = new ArrayList<>();
        TestLockGuard guard = new TestLockGuard(lock, root, lock.fingerprints(root), saved::add);
        put("src/test/NewTest.java", "x");
        guard.verify();
        guard.verify();
        assertEquals(1, saved.size());
    }

    @Test
    void theLockedTestRunnerRunsNothingWhenTheLockIsBroken() throws IOException {
        List<String> ran = new ArrayList<>();
        TestRunner inner = (command, timeout) -> {
            ran.add(command);
            return new TestRunner.TestResult(0, "ok", false);
        };
        TestLockGuard guard = new TestLockGuard(lock, root, lock.fingerprints(root), m -> { });
        LockedTestRunner runner = new LockedTestRunner(inner, guard);

        assertTrue(runner.run("cmd", Duration.ofSeconds(1)).passed());
        assertEquals(List.of("cmd"), ran);

        put("src/test/AlphaTest.java", "changed");
        assertThrows(StopRunException.class, () -> runner.run("cmd2", Duration.ofSeconds(1)));
        assertEquals(List.of("cmd"), ran, "the command must not run when the lock is broken");
    }

    @Test
    void customPatternsCanBeUsed() throws IOException {
        TestLock custom = new TestLock(List.of("README.md"));
        assertEquals(List.of("README.md"), List.copyOf(custom.fingerprints(root).keySet()));
    }
}
