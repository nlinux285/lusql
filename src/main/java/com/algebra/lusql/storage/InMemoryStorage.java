package com.algebra.lusql.storage;

import com.algebra.lusql.catalog.Catalog;
import com.algebra.lusql.catalog.Column;
import com.algebra.lusql.catalog.NoSuchTableException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;

/**
 * A storage engine that keeps the rows of every table in memory, in a Java list.
 * The slot of a row is its index in the list of its table.
 * Deleted rows leave a tombstone (a null slot), so the other rows keep their RIDs.
 */
public final class InMemoryStorage implements StorageEngine {

    private final Catalog catalog;
    private final LinkedHashMap<String, List<Object[]>> stores = new LinkedHashMap<>();
    private final List<StorageListener> listeners = new ArrayList<>();

    /**
     * Creates a storage that checks rows against the shapes kept in the given catalog.
     *
     * @param catalog the catalog that describes the tables
     */
    public InMemoryStorage(Catalog catalog) {
        if (catalog == null) {
            throw new IllegalArgumentException("catalog must not be null");
        }
        this.catalog = catalog;
    }

    /**
     * Adds a listener that is told about every successful insert, delete and update.
     *
     * @param listener the listener to add
     */
    public void addListener(StorageListener listener) {
        if (listener == null) {
            throw new IllegalArgumentException("listener must not be null");
        }
        listeners.add(listener);
    }

    /** Starts an empty store for the table. */
    @Override
    public void createTable(String table) {
        if (table == null) {
            throw new IllegalArgumentException("table must not be null");
        }
        if (stores.containsKey(table)) {
            throw new IllegalArgumentException("store for table '" + table + "' already exists");
        }
        stores.put(table, new ArrayList<>());
    }

    /** Removes the store of the table together with its rows. */
    @Override
    public void dropTable(String table) {
        if (table == null || !stores.containsKey(table)) {
            throw new NoSuchTableException(table);
        }
        stores.remove(table);
    }

    /** Checks the values against the catalog and stores them as a new row. */
    @Override
    public RID insert(String table, List<Object> values) {
        List<Object[]> store = store(table);
        check(table, values);
        Object[] stored = values.toArray();
        store.add(stored);
        RID rid = new RID(store.size() - 1);
        Row newRow = new Row(rid, padded(table, stored));
        for (StorageListener listener : listeners) {
            listener.rowInserted(table, newRow);
        }
        return rid;
    }

    /** Returns the row with the given RID, or empty when there is no such live row. */
    @Override
    public Optional<Row> get(String table, RID rid) {
        List<Object[]> store = store(table);
        if (rid == null) {
            throw new IllegalArgumentException("rid must not be null");
        }
        if (rid.slot() < 0 || rid.slot() >= store.size()) {
            return Optional.empty();
        }
        Object[] stored = store.get((int) rid.slot());
        if (stored == null) {
            return Optional.empty();
        }
        return Optional.of(new Row(rid, padded(table, stored)));
    }

    /** Returns a new list with all live rows of the table in slot order. */
    @Override
    public List<Row> scan(String table) {
        List<Object[]> store = store(table);
        List<Row> result = new ArrayList<>();
        for (int i = 0; i < store.size(); i++) {
            Object[] stored = store.get(i);
            if (stored != null) {
                result.add(new Row(new RID(i), padded(table, stored)));
            }
        }
        return result;
    }

    /** Marks the slot of the row as dead and returns true, or returns false when there is no live row. */
    @Override
    public boolean delete(String table, RID rid) {
        List<Object[]> store = store(table);
        if (rid == null) {
            throw new IllegalArgumentException("rid must not be null");
        }
        if (rid.slot() < 0 || rid.slot() >= store.size()) {
            return false;
        }
        int slot = (int) rid.slot();
        Object[] stored = store.get(slot);
        if (stored == null) {
            return false;
        }
        Row oldRow = new Row(rid, padded(table, stored));
        store.set(slot, null);
        for (StorageListener listener : listeners) {
            listener.rowDeleted(table, oldRow);
        }
        return true;
    }

    /** Replaces the values of a live row in place, keeping its RID. */
    @Override
    public void update(String table, RID rid, List<Object> values) {
        List<Object[]> store = store(table);
        if (rid == null) {
            throw new IllegalArgumentException("rid must not be null");
        }
        if (rid.slot() < 0 || rid.slot() >= store.size() || store.get((int) rid.slot()) == null) {
            throw new NoSuchRowException(table, rid);
        }
        check(table, values);
        int slot = (int) rid.slot();
        Row oldRow = new Row(rid, padded(table, store.get(slot)));
        Object[] stored = values.toArray();
        store.set(slot, stored);
        Row newRow = new Row(rid, padded(table, stored));
        for (StorageListener listener : listeners) {
            listener.rowUpdated(table, oldRow, newRow);
        }
    }

    /** Checks a list of values against the columns of the table. */
    private void check(String table, List<Object> values) {
        List<Column> columns = catalog.get(table).columns();
        if (values == null) {
            throw new IllegalArgumentException("values must not be null");
        }
        if (values.size() != columns.size()) {
            throw new IllegalArgumentException("table '" + table + "' has " + columns.size()
                    + " columns but " + values.size() + " values were given");
        }
        for (int i = 0; i < columns.size(); i++) {
            Column column = columns.get(i);
            Object value = values.get(i);
            if (value == null) {
                if (!column.nullable()) {
                    throw new IllegalArgumentException("column '" + column.name() + "' does not accept NULL");
                }
            } else if (!column.type().accepts(value)) {
                throw new IllegalArgumentException("column '" + column.name() + "' expects "
                        + column.type().name() + " but got " + value.getClass().getSimpleName());
            }
        }
    }

    private List<Object[]> store(String table) {
        List<Object[]> store = table == null ? null : stores.get(table);
        if (store == null) {
            throw new NoSuchTableException(table);
        }
        return store;
    }

    /** Returns the stored values with NULL added for columns created after the row was stored. */
    private List<Object> padded(String table, Object[] stored) {
        int width = catalog.get(table).columns().size();
        Object[] copy = Arrays.copyOf(stored, Math.max(width, stored.length));
        return Arrays.asList(copy);
    }
}
