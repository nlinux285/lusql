package com.algebra.lusql.catalog;

/**
 * Placeholder description of an index. It is only stored for now;
 * real indexes come in a later phase.
 *
 * @param name   the index name, must not be blank
 * @param column the indexed column name, must not be blank
 * @param kind   the kind of index, must not be blank
 */
public record IndexDef(String name, String column, String kind) {

    /**
     * Checks that name, column and kind are not null or blank.
     */
    public IndexDef {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("index name must not be blank");
        }
        if (column == null || column.isBlank()) {
            throw new IllegalArgumentException("index column must not be blank");
        }
        if (kind == null || kind.isBlank()) {
            throw new IllegalArgumentException("index kind must not be blank");
        }
    }
}
