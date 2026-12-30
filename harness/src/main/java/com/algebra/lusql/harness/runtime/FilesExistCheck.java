package com.algebra.lusql.harness.runtime;

import java.io.IOException;
import java.util.Optional;
import java.util.Set;

/** A final-state check that only looks whether every file the model wrote still exists (no test is run). */
public final class FilesExistCheck implements FinalStateCheck {

    private final ProjectFiles files;

    public FilesExistCheck(ProjectFiles files) {
        this.files = files;
    }

    @Override
    public Optional<String> problem(Set<String> filesWritten) {
        try {
            for (String path : filesWritten) {
                if (!files.exists(path)) {
                    return Optional.of("the file '" + path + "' that the model wrote does not exist");
                }
            }
            return Optional.empty();
        } catch (IOException | ActionException e) {
            return Optional.of("the file check could not run: " + e.getMessage());
        }
    }
}
