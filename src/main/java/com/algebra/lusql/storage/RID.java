package com.algebra.lusql.storage;

/**
 * The address of one row inside ONE table.
 *
 * <p>The RID is the position (slot) of a row inside a single table. The table
 * is given separately to every StorageEngine method, so a RID alone does not
 * say which table it belongs to.
 *
 * <p>A RID is compared by value (records do this). This matters for numbers
 * above 127, where two separate objects with the same slot must still be
 * equal.
 *
 * @param slot the position of the row in its table, never negative
 */
public record RID(long slot) {

    /**
     * Creates a RID.
     *
     * @throws IllegalArgumentException if the slot is below 0
     */
    public RID {
        if (slot < 0) {
            throw new IllegalArgumentException("slot must not be negative");
        }
    }
}
