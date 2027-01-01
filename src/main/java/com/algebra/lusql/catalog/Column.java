package com.algebra.lusql.catalog;

/**
 * One column of a table: its name, its type and whether it accepts NULL.
 * The name is kept exactly as given (case-sensitive, no trimming).
 *
 * @param name     the column name, never blank
 * @param type     the column type, never null
 * @param nullable true if the column accepts NULL values
 */
public record Column(String name, Type type, boolean nullable) {

    /**
     * Checks the arguments.
     *
     * @throws IllegalArgumentException if the name is blank or the type is null
     */
    public Column {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("column name must not be blank");
        }
        if (type == null) {
            throw new IllegalArgumentException("column type must not be null");
        }
    }
}
