package com.algebra.lusql.harness.runtime;

import com.algebra.lusql.harness.io.AtomicFile;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * The controller's hands for files. Reading is allowed anywhere inside the project except secrets
 * and the git folder. Writing is allowed only for files that match the Stage's allowed patterns.
 * A path that leaves the project (for example {@code ../x}, an absolute path, or a link pointing
 * outside) is forbidden, and forbidden requests throw {@link ActionException}. A normal problem,
 * such as a file that does not exist, is not forbidden: it is reported back to the model as text.
 */
public final class ProjectFiles implements FileAccess {

    static final int MAX_READ_CHARS = 100_000;
    static final int MAX_WRITE_CHARS = 1_000_000;

    private final Path root;
    private final Path realRoot;
    private final List<String> writable;

    public ProjectFiles(Path root, List<String> writablePatterns) throws IOException {
        this.root = root.toAbsolutePath().normalize();
        this.realRoot = this.root.toRealPath();
        this.writable = List.copyOf(writablePatterns);
    }

    /** Reads a file. A missing file or a folder gives an "error: ..." text, not an exception. */
    @Override
    public String read(String path) throws IOException {
        String relative = normalize(path);
        if (isSecret(relative)) {
            throw new ActionException("reading '" + relative + "' is forbidden");
        }
        Path target = resolveInside(relative);
        if (!Files.exists(target)) {
            return "error: file not found: " + relative;
        }
        if (Files.isDirectory(target)) {
            return "error: '" + relative + "' is a folder, not a file";
        }
        byte[] bytes = Files.readAllBytes(target);
        String text = new String(bytes, StandardCharsets.UTF_8);
        if (text.length() > MAX_READ_CHARS) {
            return text.substring(0, MAX_READ_CHARS) + "\n[cut off: the file has " + text.length()
                    + " characters, only the first " + MAX_READ_CHARS + " are shown]";
        }
        return text;
    }

    /** Writes a file that matches the allowed patterns. Returns a short confirmation. */
    @Override
    public String write(String path, String content) throws IOException {
        String relative = normalize(path);
        if (writable.stream().noneMatch(glob -> GlobMatcher.matches(glob, relative))) {
            throw new ActionException("writing '" + relative + "' is forbidden: it is not one of this Stage's allowed files");
        }
        if (content.length() > MAX_WRITE_CHARS) {
            throw new ActionException("the file content is too large (" + content.length() + " characters)");
        }
        Path target = resolveInside(relative);
        if (Files.isDirectory(target)) {
            throw new ActionException("'" + relative + "' is a folder");
        }
        AtomicFile.write(target, content.getBytes(StandardCharsets.UTF_8));
        return "wrote " + content.length() + " characters to " + relative;
    }

    /** True if the file exists inside the project. */
    @Override
    public boolean exists(String path) throws IOException {
        return Files.isRegularFile(resolveInside(normalize(path)));
    }

    /** Checks the shape of a relative path and returns it unchanged. */
    static String normalize(String path) {
        if (path == null || path.isBlank()) {
            throw new ActionException("the path is empty");
        }
        if (path.length() > 260 || path.indexOf('\0') >= 0 || path.indexOf('\\') >= 0 || path.indexOf(':') >= 0
                || path.startsWith("/")) {
            throw new ActionException("the path '" + path + "' is not a plain relative path with '/' separators");
        }
        for (String part : path.split("/", -1)) {
            if (part.isEmpty() || part.equals(".") || part.equals("..")) {
                throw new ActionException("the path '" + path + "' must not contain empty, '.' or '..' parts");
            }
        }
        return path;
    }

    private static boolean isSecret(String relative) {
        for (String part : relative.split("/")) {
            if (part.equals(".git") || part.startsWith(".env")) {
                return true;
            }
        }
        return relative.endsWith(".pem") || relative.endsWith(".key");
    }

    private Path resolveInside(String relative) throws IOException {
        Path target = root.resolve(relative).normalize();
        if (!target.startsWith(root)) {
            throw new ActionException("the path '" + relative + "' leaves the project");
        }
        Path existing = target;
        while (existing != null && !Files.exists(existing)) {
            existing = existing.getParent();
        }
        if (existing == null || !existing.toRealPath().startsWith(realRoot)) {
            throw new ActionException("the path '" + relative + "' leaves the project (through a link)");
        }
        return target;
    }
}
