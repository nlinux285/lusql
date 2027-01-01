package com.algebra.lusql.catalog;

/**
 * Thrown when a table with the given name does not exist in the catalog.
 */
public class NoSuchTableException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String table;

    /**
     * Creates the exception for the given table name.
     *
     * @param table the name of the missing table
     */
    public NoSuchTableException(String table) {
        super("no such table '" + table + "'");
        this.table = table;
    }

    /**
     * Returns the name of the missing table.
     *
     * @return the table name
     */
    public String table() {
        return table;
    }
}
