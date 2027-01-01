package com.algebra.lusql.storage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One live row of a table: its address (RID) and its values.
 *
 * <p>The values are stored as an unmodifiable copy of the list given to the
 * constructor. A value may be null, which means SQL NULL. For this reason the
 * copy is made without List.copyOf, which rejects null elements.
 *
 * @param rid    the address of the row inside its table, never null
 * @param values the values of the row, one per column, never null
 */
public record Row(RID rid, List<Object> values) {

    /**
     * Checks the arguments and stores an unmodifiable copy of the values.
     *
     * @throws IllegalArgumentException if rid or values is null
     */
    public Row {
        if (rid == null) {
            throw new IllegalArgumentException("rid must not be null");
        }
        if (values == null) {
            throw new IllegalArgumentException("values must not be null");
        }
        values = Collections.unmodifiableList(new ArrayList<>(values));
    }
}
