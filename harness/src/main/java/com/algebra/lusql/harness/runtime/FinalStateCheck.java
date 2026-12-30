package com.algebra.lusql.harness.runtime;

import java.util.Optional;
import java.util.Set;

/**
 * The controller's own check after the model says "done": it does not believe the model, it looks.
 * Returns a problem description, or empty if everything is in order.
 */
@FunctionalInterface
public interface FinalStateCheck {

    /** @param filesWritten the files the model wrote during this run */
    Optional<String> problem(Set<String> filesWritten);
}
