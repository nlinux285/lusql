package com.algebra.lusql.storage;

/**
 * Thrown when an operation needs a live row at a given RID in a given table
 * and no such row exists (it was never inserted, or it was deleted).
 *
 * <p>This is an unchecked exception. For an unknown table the storage layer
 * uses com.algebra.lusql.catalog.NoSuchTableException instead.
 */
public class NoSuchRowException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String table;
    private final transient RID rid;

    /**
     * Creates the exception.
     *
     * @param table the name of the table that was searched
     * @param rid   the RID that has no live row
     */
    public NoSuchRowException(String table, RID rid) {
        super("no row at slot " + rid.slot() + " in table '" + table + "'");
        this.table = table;
        this.rid = rid;
    }

    /**
     * Returns the name of the table that was searched.
     *
     * @return the table name
     */
    public String table() {
        return table;
    }

    /**
     * Returns the RID that has no live row.
     *
     * @return the RID
     */
    public RID rid() {
        return rid;
    }
}
