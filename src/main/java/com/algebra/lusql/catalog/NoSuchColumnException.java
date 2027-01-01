package com.algebra.lusql.catalog;

/**
 * Thrown when a column name is not found in a table schema.
 */
public class NoSuchColumnException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String table;
    private final String column;

    /**
     * Creates the exception.
     *
     * @param table the table name
     * @param column the column name that was not found
     */
    public NoSuchColumnException(String table, String column) {
        super("table '" + table + "' has no column '" + column + "'");
        this.table = table;
        this.column = column;
    }

    /**
     * Returns the table name.
     *
     * @return the table name
     */
    public String table() {
        return table;
    }

    /**
     * Returns the column name that was not found.
     *
     * @return the column name
     */
    public String column() {
        return column;
    }
}
