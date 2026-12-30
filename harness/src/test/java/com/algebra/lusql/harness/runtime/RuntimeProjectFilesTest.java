package com.algebra.lusql.harness.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The controller's hands: what a model may read and write, and what is forbidden. */
class RuntimeProjectFilesTest {

    @TempDir
    Path root;

    ProjectFiles files;

    @BeforeEach
    void setUp() throws IOException {
        files = new ProjectFiles(root, List.of("hello.txt", "src/**", "docs/*.md"));
    }

    private void create(String relative, String text) throws IOException {
        Path file = root.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }

    // ---- patterns ----

    @ParameterizedTest
    @CsvSource({
            "src/**, src/a.txt, true",
            "src/**, src/a/b/c.txt, true",
            "src/**, srcx/a.txt, false",
            "src/**, other/src/a.txt, false",
            "docs/*.md, docs/a.md, true",
            "docs/*.md, docs/sub/a.md, false",
            "docs/*.md, docs/a.txt, false",
            "**/Foo.java, Foo.java, true",
            "**/Foo.java, a/b/Foo.java, true",
            "**/Foo.java, a/b/Bar.java, false",
            "a?c.txt, abc.txt, true",
            "a?c.txt, a/c.txt, false",
            "hello.txt, hello.txt, true",
            "hello.txt, Hello.txt, false",
            "hello.txt, helloxtxt, false",
            "a.b+c, a.b+c, true",
            "a.b+c, aXb+c, false"})
    void patternsMatchAsDocumented(String glob, String path, boolean expected) {
        assertEquals(expected, GlobMatcher.matches(glob, path));
    }

    // ---- path shape ----

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "../x", "a/../b", "/abs/x", "C:/x", "a\\b", "a//b", "./a", "a/", "a/./b", "x\0y"})
    void badPathsAreForbiddenForReadAndWrite(String path) {
        assertThrows(ActionException.class, () -> files.read(path));
        assertThrows(ActionException.class, () -> files.write(path, "x"));
        assertThrows(ActionException.class, () -> files.exists(path));
    }

    @Test
    void aNullPathIsForbidden() {
        assertThrows(ActionException.class, () -> files.read(null));
    }

    @Test
    void aVeryLongPathIsForbidden() {
        assertThrows(ActionException.class, () -> files.read("a".repeat(300)));
    }

    // ---- reading ----

    @Test
    void anyProjectFileCanBeReadEvenOutsideTheWritablePatterns() throws IOException {
        create("other/notes.txt", "caf\u00e9");
        assertEquals("caf\u00e9", files.read("other/notes.txt"));
    }

    @Test
    void aMissingFileOrAFolderIsReportedAsTextNotAsAnException() throws IOException {
        create("src/a.txt", "x");
        assertEquals("error: file not found: nope.txt", files.read("nope.txt"));
        assertTrue(files.read("src").startsWith("error: 'src' is a folder"));
    }

    @Test
    void aLargeFileIsCutOffAndSaysSo() throws IOException {
        create("big.txt", "x".repeat(ProjectFiles.MAX_READ_CHARS + 500));
        String text = files.read("big.txt");
        assertTrue(text.startsWith("x".repeat(100)));
        assertTrue(text.contains("[cut off:"));
        assertTrue(text.length() < ProjectFiles.MAX_READ_CHARS + 200);
    }

    @ParameterizedTest
    @ValueSource(strings = {".git/config", "a/.git/HEAD", ".env", "app/.env.local", "certs/server.pem", "id.key"})
    void secretsAndTheGitFolderCannotBeRead(String path) throws IOException {
        create(path, "secret");
        ActionException error = assertThrows(ActionException.class, () -> files.read(path));
        assertTrue(error.getMessage().contains("forbidden"));
    }

    @Test
    void aFileNamedLikeASecretButNotOneIsReadable() throws IOException {
        create("environment.txt", "fine");
        create("monkey.txt", "fine");
        assertEquals("fine", files.read("environment.txt"));
        assertEquals("fine", files.read("monkey.txt"));
    }

    // ---- writing ----

    @Test
    void anAllowedFileIsWrittenAndFoldersAreCreated() throws IOException {
        assertEquals("wrote 2 characters to hello.txt", files.write("hello.txt", "hi"));
        assertEquals("hi", Files.readString(root.resolve("hello.txt")));
        files.write("src/deep/er/A.java", "class A {}");
        assertEquals("class A {}", Files.readString(root.resolve("src/deep/er/A.java")));
        files.write("docs/readme.md", "# x");
        assertTrue(Files.exists(root.resolve("docs/readme.md")));
    }

    @Test
    void writingReplacesTheOldContentCompletely() throws IOException {
        files.write("hello.txt", "a much longer first version");
        files.write("hello.txt", "hi");
        assertEquals("hi", Files.readString(root.resolve("hello.txt")));
    }

    @Test
    void nonAsciiContentIsStoredAsUtf8() throws IOException {
        files.write("hello.txt", "caf\u00e9 \u2013 na\u00efve");
        assertEquals("caf\u00e9 \u2013 na\u00efve", Files.readString(root.resolve("hello.txt"), StandardCharsets.UTF_8));
    }

    @ParameterizedTest
    @ValueSource(strings = {"other.txt", "docs/sub/a.md", "docs/a.txt", "PLAN.md", "harness/build.gradle", "Hello.txt"})
    void aFileOutsideTheAllowedPatternsIsForbiddenAndNothingIsCreated(String path) {
        ActionException error = assertThrows(ActionException.class, () -> files.write(path, "x"));
        assertTrue(error.getMessage().contains("not one of this Stage's allowed files"), error.getMessage());
        assertFalse(Files.exists(root.resolve(path)));
    }

    @Test
    void aWritePatternDoesNotUnlockEscapingTheProject() {
        ProjectFiles everything = assertDoesNotThrowCreate(List.of("**"));
        assertThrows(ActionException.class, () -> everything.write("../escape.txt", "x"));
        assertFalse(Files.exists(root.getParent().resolve("escape.txt")));
    }

    private ProjectFiles assertDoesNotThrowCreate(List<String> patterns) {
        try {
            return new ProjectFiles(root, patterns);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void anOversizedWriteIsForbidden() {
        assertThrows(ActionException.class,
                () -> files.write("hello.txt", "x".repeat(ProjectFiles.MAX_WRITE_CHARS + 1)));
        assertFalse(Files.exists(root.resolve("hello.txt")));
    }

    @Test
    void writingOntoAFolderIsForbidden() throws IOException {
        Files.createDirectories(root.resolve("src"));
        ProjectFiles all = assertDoesNotThrowCreate(List.of("**"));
        assertThrows(ActionException.class, () -> all.write("src", "x"));
    }

    @Test
    void noTemporaryFileIsLeftBehind() throws IOException {
        files.write("src/A.java", "x");
        try (var listing = Files.list(root.resolve("src"))) {
            assertEquals(List.of("A.java"), listing.map(p -> p.getFileName().toString()).toList());
        }
    }

    // ---- exists ----

    @Test
    void existsIsTrueOnlyForRealFiles() throws IOException {
        create("src/a.txt", "x");
        assertTrue(files.exists("src/a.txt"));
        assertFalse(files.exists("src/missing.txt"));
        assertFalse(files.exists("src"));
    }

    // ---- links that point outside the project ----

    @Test
    void aLinkThatPointsOutsideTheProjectIsForbidden(@TempDir Path outside) throws Exception {
        Files.writeString(outside.resolve("secret.txt"), "outside data");
        Path link = root.resolve("link");
        if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) {
            Process process = new ProcessBuilder("cmd", "/c", "mklink", "/J", link.toString(), outside.toString())
                    .redirectErrorStream(true).start();
            process.getInputStream().readAllBytes();
            assertEquals(0, process.waitFor(), "could not create a directory junction for the test");
        } else {
            Files.createSymbolicLink(link, outside);
        }
        assertThrows(ActionException.class, () -> files.read("link/secret.txt"));
        ProjectFiles all = assertDoesNotThrowCreate(List.of("**"));
        assertThrows(ActionException.class, () -> all.write("link/new.txt", "x"));
        assertFalse(Files.exists(outside.resolve("new.txt")));
    }
}
