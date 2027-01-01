package com.algebra.lusql.storage;

import java.util.List;
import java.util.Optional;

/**
 * The promises of the storage layer. Every storage (memory now, disk later)
 * must keep these promises. The storage layer holds the rows of every table;
 * the catalog holds only the shapes of the tables.
 *
 * <p>RIDs are stable: a RID is the address of one row inside one table. A RID
 * never changes while its row exists, and it is never given to another row,
 * even after the row is deleted. Indexes may therefore point at a RID safely.
 *
 * <p>Every method that takes a table name fails with
 * {@link com.algebra.lusql.catalog.NoSuchTableException} for an unknown table,
 * except createTable, which creates the table store.
 */
public interface StorageEngine {

    /**
     * Starts an empty store for the table.
     *
     * <p>Fails with IllegalArgumentException if a store for that name already
     * exists.
     *
     * @param table the name of the table
     */
    void createTable(String table);

    /**
     * Removes the store and all its rows.
     *
     * <p>Fails with {@link com.algebra.lusql.catalog.NoSuchTableException} if
     * there is no such table.
     *
     * @param table the name of the table
     */
    void dropTable(String table);

    /**
     * Stores one new row and returns its RID. The values must match the
     * columns of the table in the catalog: a wrong number of values or a value
     * of the wrong type (a null is allowed only for a column that accepts NULL)
     * fails with IllegalArgumentException and stores nothing.
     *
     * <p>Fails with {@link com.algebra.lusql.catalog.NoSuchTableException} for
     * an unknown table. RIDs of one table grow upwards and a RID is never
     * reused.
     *
     * @param table  the name of the table
     * @param values the values of the new row, one per column
     * @return the RID of the new row
     */
    RID insert(String table, List<Object> values);

    /**
     * Returns the live row at that RID, or Optional.empty() when no live row is
     * there (never inserted, or deleted). It never throws for a missing row.
     *
     * <p>Rows stored before a column was added with ALTER ADD COLUMN read NULL
     * in the new columns (the row returned always has one value per current
     * column). Fails with {@link com.algebra.lusql.catalog.NoSuchTableException}
     * for an unknown table.
     *
     * @param table the name of the table
     * @param rid   the address of the row
     * @return the live row, or empty
     */
    Optional<Row> get(String table, RID rid);

    /**
     * Deletes the row and returns true; returns false when no live row was
     * there (so deleting twice is harmless). The slot stays reserved (a
     * tombstone), so no other row changes its RID.
     *
     * <p>Fails with {@link com.algebra.lusql.catalog.NoSuchTableException} for
     * an unknown table.
     *
     * @param table the name of the table
     * @param rid   the address of the row
     * @return true if a live row was deleted, false otherwise
     */
    boolean delete(String table, RID rid);

    /**
     * Replaces the values of the live row at that RID; the RID stays the same.
     * The new values are checked like in insert BEFORE anything changes, so a
     * failed update leaves the row as it was.
     *
     * <p>Fails with {@link NoSuchRowException} when no live row is there. Fails
     * with {@link com.algebra.lusql.catalog.NoSuchTableException} for an unknown
     * table.
     *
     * @param table  the name of the table
     * @param rid    the address of the row
     * @param values the new values, one per column
     */
    void update(String table, RID rid, List<Object> values);

    /**
     * Returns all live rows of the table, in RID order, as a copy (changing the
     * returned list never changes the store). Deleted rows are skipped.
     *
     * <p>Fails with {@link com.algebra.lusql.catalog.NoSuchTableException} for
     * an unknown table.
     *
     * @param table the name of the table
     * @return the live rows in RID order
     */
    List<Row> scan(String table);
}
