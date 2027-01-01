package com.algebra.lusql.catalog;

/**
 * Thrown when a table is created under a name that is already taken.
 */
public class TableAlreadyExistsException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String table;

    /**
     * Creates the exception for the given table name.
     *
     * @param table the name of the table that already exists
     */
    public TableAlreadyExistsException(String table) {
        super("table '" + table + "' already exists");
        this.table = table;
    }

    /**
     * Returns the name of the table that already exists.
     *
     * @return the table name
     */
    public String table() {
        return table;
    }
}
