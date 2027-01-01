package com.algebra.lusql.catalog;

import java.util.LinkedHashMap;
import java.util.List;

/**
 * Keeps the schema of every table by table name. Names are compared exactly as
 * written (case-sensitive). The catalog holds no rows, only shapes. Every method
 * that can fail checks everything before it changes anything, so a failed call
 * leaves the catalog exactly as it was. This class is not safe for several threads.
 */
public final class Catalog {

    private final LinkedHashMap<String, TableSchema> tables = new LinkedHashMap<>();

    /**
     * Creates an empty catalog.
     */
    public Catalog() {
    }

    /**
     * Adds a table to the catalog.
     *
     * @param schema the schema of the new table
     * @throws IllegalArgumentException if the schema is null
     * @throws TableAlreadyExistsException if a table with that name exists
     */
    public void create(TableSchema schema) {
        if (schema == null) {
            throw new IllegalArgumentException("schema must not be null");
        }
        if (tables.containsKey(schema.name())) {
            throw new TableAlreadyExistsException(schema.name());
        }
        tables.put(schema.name(), schema);
    }

    /**
     * Returns the schema of the named table.
     *
     * @param name the table name
     * @return the stored schema
     * @throws NoSuchTableException if there is no such table (also for null)
     */
    public TableSchema get(String name) {
        TableSchema schema = name == null ? null : tables.get(name);
        if (schema == null) {
            throw new NoSuchTableException(name);
        }
        return schema;
    }

    /**
     * Tells whether a table with this exact name exists.
     *
     * @param name the table name
     * @return true if the table exists, false for unknown names and null
     */
    public boolean exists(String name) {
        return name != null && tables.containsKey(name);
    }

    /**
     * Returns the table names in the order the tables were created.
     *
     * @return an unmodifiable copy of the names
     */
    public List<String> tables() {
        return List.copyOf(tables.keySet());
    }

    /**
     * Removes a table from the catalog.
     *
     * @param name the table name
     * @throws NoSuchTableException if there is no such table (also for null)
     */
    public void drop(String name) {
        if (!exists(name)) {
            throw new NoSuchTableException(name);
        }
        tables.remove(name);
    }
}
