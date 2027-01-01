package com.algebra.lusql.catalog;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Immutable description of one table: its name, its ordered columns and its
 * index definitions. The order of the columns is the order of the slots of a row.
 * Column names are compared exactly as written (case-sensitive).
 *
 * @param name the table name
 * @param columns the columns in slot order
 * @param indexDefs the stored index definitions
 */
public record TableSchema(String name, List<Column> columns, List<IndexDef> indexDefs) {

    /**
     * Validates the input and stores unmodifiable copies of the lists.
     */
    public TableSchema {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("table name must not be blank");
        }
        if (columns == null) {
            throw new IllegalArgumentException("a table needs at least one column");
        }
        if (columns.isEmpty()) {
            throw new IllegalArgumentException("a table needs at least one column");
        }
        Set<String> columnNames = new HashSet<>();
        for (Column c : columns) {
            if (c == null) {
                throw new IllegalArgumentException("a column must not be null");
            }
            if (!columnNames.add(c.name())) {
                throw new IllegalArgumentException("duplicate column name '" + c.name() + "'");
            }
        }
        if (indexDefs == null) {
            indexDefs = List.of();
        }
        Set<String> indexNames = new HashSet<>();
        for (IndexDef d : indexDefs) {
            if (d == null) {
                throw new IllegalArgumentException("an index definition must not be null");
            }
            if (!columnNames.contains(d.column())) {
                throw new IllegalArgumentException("index '" + d.name()
                        + "' refers to the unknown column '" + d.column() + "'");
            }
            if (!indexNames.add(d.name())) {
                throw new IllegalArgumentException("duplicate index name '" + d.name() + "'");
            }
        }
        columns = List.copyOf(columns);
        indexDefs = List.copyOf(indexDefs);
    }

    /**
     * Creates a schema without index definitions.
     *
     * @param name the table name
     * @param columns the columns in slot order
     */
    public TableSchema(String name, List<Column> columns) {
        this(name, columns, List.of());
    }

    /**
     * Returns the position of the column with exactly the given name.
     *
     * @param column the column name (case-sensitive)
     * @return the zero-based position
     * @throws NoSuchColumnException if there is no such column
     */
    public int indexOf(String column) {
        for (int i = 0; i < columns.size(); i++) {
            if (columns.get(i).name().equals(column)) {
                return i;
            }
        }
        throw new NoSuchColumnException(name, column);
    }
}
