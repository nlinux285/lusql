package com.algebra.lusql.storage;

/**
 * Receives a message after every successful insert, delete and update of an InMemoryStorage.
 * Called after the change was made, only for successful changes, in the order the listeners were added.
 */
public interface StorageListener {

    /**
     * Called after a row was inserted.
     *
     * @param table the table name
     * @param row the new row with its RID and values as read
     */
    void rowInserted(String table, Row row);

    /**
     * Called after a row was deleted.
     *
     * @param table the table name
     * @param oldRow the row as it was before the delete
     */
    void rowDeleted(String table, Row oldRow);

    /**
     * Called after a row was updated.
     *
     * @param table the table name
     * @param oldRow the row as it was before the update
     * @param newRow the row as it is after the update
     */
    void rowUpdated(String table, Row oldRow, Row newRow);
}
