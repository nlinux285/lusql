package com.algebra.lusql.harness.tools;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Turns a relative path into a path inside the project root.
 * Refuses absolute paths, drive or UNC paths, '..' segments and anything that ends up outside the root
 * (also through symbolic links of existing parts of the path).
 */
public final class PathGuard {

    /** Thrown when a path is refused. */
    public static final class PathRefusedException extends Exception {
        public PathRefusedException(String message) {
            super(message);
        }
    }

    private final Path root;

    public PathGuard(Path root) {
        Objects.requireNonNull(root, "root");
        Path abs = root.toAbsolutePath().normalize();
        Path real = abs;
        try {
            if (Files.exists(abs)) {
                real = abs.toRealPath();
            }
        } catch (IOException e) {
            real = abs;
        }
        this.root = real;
    }

    public Path root() {
        return root;
    }

    /**
     * Resolves a relative path inside the root.
     *
     * @throws PathRefusedException when the path is empty, absolute, contains '..' or leaves the root
     */
    public Path resolve(String relative) throws PathRefusedException {
        if (relative == null || relative.isBlank()) {
            throw new PathRefusedException("path must not be empty");
        }
        if (relative.indexOf('\0') >= 0) {
            throw new PathRefusedException("path contains a NUL character");
        }
        String unified = relative.replace('\\', '/');
        if (unified.startsWith("/") || unified.startsWith("~")) {
            throw new PathRefusedException("absolute paths are not allowed: " + relative);
        }
        if (unified.length() >= 2 && Character.isLetter(unified.charAt(0)) && unified.charAt(1) == ':') {
            throw new PathRefusedException("drive paths are not allowed: " + relative);
        }
        if (unified.contains(":")) {
            throw new PathRefusedException("':' is not allowed in a path: " + relative);
        }
        for (String segment : unified.split("/")) {
            if (segment.equals("..")) {
                throw new PathRefusedException("'..' is not allowed in a path: " + relative);
            }
        }
        Path given;
        try {
            given = Path.of(unified);
        } catch (InvalidPathException e) {
            throw new PathRefusedException("invalid path: " + relative);
        }
        if (given.isAbsolute() || given.getRoot() != null) {
            throw new PathRefusedException("absolute paths are not allowed: " + relative);
        }
        Path resolved = root.resolve(given).normalize();
        if (!resolved.startsWith(root) || resolved.equals(root)) {
            throw new PathRefusedException("path is outside the project root: " + relative);
        }
        Path existing = resolved;
        while (existing != null && !Files.exists(existing, LinkOption.NOFOLLOW_LINKS)) {
            existing = existing.getParent();
        }
        if (existing != null) {
            try {
                Path real = existing.toRealPath();
                if (!real.startsWith(root)) {
                    throw new PathRefusedException("path leaves the project root through a link: " + relative);
                }
            } catch (IOException e) {
                throw new PathRefusedException("cannot check path: " + relative);
            }
        }
        return resolved;
    }

    /** The path relative to the root with '/' separators, for matching against patterns. */
    public String relativeName(Path resolved) {
        return root.relativize(resolved).toString().replace('\\', '/');
    }
}
