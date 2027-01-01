package com.algebra.lusql.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.catalog.Catalog;
import com.algebra.lusql.catalog.Column;
import com.algebra.lusql.catalog.NoSuchTableException;
import com.algebra.lusql.catalog.TableSchema;
import com.algebra.lusql.catalog.Type;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

/** Tests for tombstone delete, update and listener notifications of InMemoryStorage. */
class TombstoneTest {

    private Catalog catalog;
    private InMemoryStorage storage;

    private void setUp() {
        catalog = new Catalog();
        catalog.create(new TableSchema("users", List.of(
                new Column("id", Type.INTEGER, false),
                new Column("name", Type.TEXT, true),
                new Column("age", Type.INTEGER, true))));
        storage = new InMemoryStorage(catalog);
        storage.createTable("users");
    }

    private static List<Object> a() {
        return Arrays.asList(1L, "Ada", 30L);
    }

    private static List<Object> b() {
        return Arrays.asList(2L, "Bob", 40L);
    }

    private static List<Object> c() {
        return Arrays.asList(3L, "Cy", 50L);
    }

    private void insertAll() {
        storage.insert("users", a());
        storage.insert("users", b());
        storage.insert("users", c());
    }

    @Test
    void ridTrap() {
        setUp();
        insertAll();
        assertTrue(storage.delete("users", new RID(1)));
        assertEquals(Optional.empty(), storage.get("users", new RID(1)));
        Row r2 = storage.get("users", new RID(2)).orElseThrow();
        assertEquals(2L, r2.rid().slot());
        assertEquals(c(), r2.values());
        List<Row> rows = storage.scan("users");
        assertEquals(2, rows.size());
        assertEquals(new Row(new RID(0), a()), rows.get(0));
        assertEquals(new Row(new RID(2), c()), rows.get(1));
    }

    @Test
    void deleteTwice() {
        setUp();
        insertAll();
        assertTrue(storage.delete("users", new RID(1)));
        List<Row> before = storage.scan("users");
        assertFalse(storage.delete("users", new RID(1)));
        assertFalse(storage.delete("users", new RID(9)));
        assertEquals(before, storage.scan("users"));
    }

    @Test
    void ridsNeverReused() {
        setUp();
        insertAll();
        assertTrue(storage.delete("users", new RID(2)));
        assertEquals(3L, storage.insert("users", a()).slot());
        setUp();
        insertAll();
        storage.delete("users", new RID(0));
        storage.delete("users", new RID(1));
        storage.delete("users", new RID(2));
        assertEquals(3L, storage.insert("users", a()).slot());
    }

    @Test
    void deleteErrors() {
        setUp();
        NoSuchTableException e = assertThrows(NoSuchTableException.class,
                () -> storage.delete("ghost", new RID(0)));
        assertEquals("no such table 'ghost'", e.getMessage());
        IllegalArgumentException i = assertThrows(IllegalArgumentException.class,
                () -> storage.delete("users", null));
        assertEquals("rid must not be null", i.getMessage());
    }

    @Test
    void updateReplacesValuesKeepsRid() {
        setUp();
        insertAll();
        storage.update("users", new RID(1), Arrays.asList(2L, "Bobby", 41L));
        Row r = storage.get("users", new RID(1)).orElseThrow();
        assertEquals(1L, r.rid().slot());
        assertEquals(Arrays.asList(2L, "Bobby", 41L), r.values());
        List<Row> rows = storage.scan("users");
        assertEquals(3, rows.size());
        assertEquals(new Row(new RID(0), a()), rows.get(0));
        assertEquals(new Row(new RID(1), Arrays.asList(2L, "Bobby", 41L)), rows.get(1));
        assertEquals(new Row(new RID(2), c()), rows.get(2));
    }

    private void failUpdate(List<Object> bad, String message) {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> storage.update("users", new RID(1), bad));
        assertEquals(message, e.getMessage());
        assertEquals(b(), storage.get("users", new RID(1)).orElseThrow().values());
    }

    @Test
    void failedUpdateChangesNothing() {
        setUp();
        insertAll();
        failUpdate(Arrays.asList(2L, "Bob"), "table 'users' has 3 columns but 2 values were given");
        failUpdate(Arrays.asList(2L, 5L, 40L), "column 'name' expects TEXT but got Long");
        failUpdate(Arrays.asList(null, "Bob", 40L), "column 'id' does not accept NULL");
        failUpdate(null, "values must not be null");
    }

    @Test
    void updateWithoutLiveRow() {
        setUp();
        insertAll();
        NoSuchRowException e = assertThrows(NoSuchRowException.class,
                () -> storage.update("users", new RID(7), a()));
        assertEquals("no row at slot 7 in table 'users'", e.getMessage());
        assertEquals("users", e.table());
        assertEquals(new RID(7), e.rid());
        storage.delete("users", new RID(1));
        assertThrows(NoSuchRowException.class, () -> storage.update("users", new RID(1), a()));
        assertEquals(Optional.empty(), storage.get("users", new RID(1)));
        IllegalArgumentException i = assertThrows(IllegalArgumentException.class,
                () -> storage.update("users", null, a()));
        assertEquals("rid must not be null", i.getMessage());
        assertThrows(NoSuchTableException.class, () -> storage.update("ghost", new RID(0), a()));
    }

    @Test
    void rowCheckedBeforeValues() {
        setUp();
        insertAll();
        storage.delete("users", new RID(1));
        assertThrows(NoSuchRowException.class,
                () -> storage.update("users", new RID(1), Arrays.asList(1L)));
    }

    @Test
    void updateCopiesList() {
        setUp();
        insertAll();
        List<Object> list = Arrays.asList(2L, "Bobby", 41L);
        storage.update("users", new RID(1), list);
        list.set(0, 99L);
        assertEquals(2L, storage.get("users", new RID(1)).orElseThrow().values().get(0));
    }

    @Test
    void updateAfterAlter() {
        setUp();
        storage.insert("users", a());
        storage.insert("users", b());
        catalog.addColumn("users", new Column("email", Type.TEXT, true));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> storage.update("users", new RID(0), a()));
        assertEquals("table 'users' has 4 columns but 3 values were given", e.getMessage());
        List<Object> four = Arrays.asList(1L, "Ada", 31L, "ada@x.org");
        storage.update("users", new RID(0), four);
        assertEquals(four, storage.get("users", new RID(0)).orElseThrow().values());
        assertEquals(Arrays.asList(2L, "Bob", 40L, null),
                storage.get("users", new RID(1)).orElseThrow().values());
    }

    private void listen(List<String> events, String tag) {
        storage.addListener(new StorageListener() {
            @Override
            public void rowInserted(String table, Row row) {
                events.add(tag + "insert " + table + " " + row.rid().slot() + " " + row.values());
            }

            @Override
            public void rowDeleted(String table, Row oldRow) {
                events.add(tag + "delete " + table + " " + oldRow.rid().slot() + " " + oldRow.values());
            }

            @Override
            public void rowUpdated(String table, Row oldRow, Row newRow) {
                events.add(tag + "update " + table + " " + oldRow.rid().slot() + " "
                        + oldRow.values() + " -> " + newRow.values());
            }
        });
    }

    @Test
    void listenerEvents() {
        setUp();
        List<String> events = new ArrayList<>();
        listen(events, "");
        storage.insert("users", a());
        assertEquals(List.of("insert users 0 [1, Ada, 30]"), events);
        storage.insert("users", b());
        storage.update("users", new RID(1), Arrays.asList(2L, "Bobby", 41L));
        storage.delete("users", new RID(0));
        assertEquals(List.of(
                "insert users 0 [1, Ada, 30]",
                "insert users 1 [2, Bob, 40]",
                "update users 1 [2, Bob, 40] -> [2, Bobby, 41]",
                "delete users 0 [1, Ada, 30]"), events);
    }

    @Test
    void noEventForFailures() {
        setUp();
        insertAll();
        List<String> events = new ArrayList<>();
        listen(events, "");
        assertThrows(IllegalArgumentException.class,
                () -> storage.insert("users", Arrays.asList(1L)));
        assertFalse(storage.delete("users", new RID(9)));
        assertThrows(IllegalArgumentException.class,
                () -> storage.update("users", new RID(1), Arrays.asList(1L)));
        assertThrows(NoSuchRowException.class,
                () -> storage.update("users", new RID(8), a()));
        assertTrue(events.isEmpty());
    }

    @Test
    void twoListenersInOrder() {
        setUp();
        List<String> events = new ArrayList<>();
        listen(events, "A:");
        listen(events, "B:");
        storage.insert("users", a());
        storage.update("users", new RID(0), b());
        storage.delete("users", new RID(0));
        assertEquals(List.of(
                "A:insert users 0 [1, Ada, 30]",
                "B:insert users 0 [1, Ada, 30]",
                "A:update users 0 [1, Ada, 30] -> [2, Bob, 40]",
                "B:update users 0 [1, Ada, 30] -> [2, Bob, 40]",
                "A:delete users 0 [2, Bob, 40]",
                "B:delete users 0 [2, Bob, 40]"), events);
    }

    @Test
    void addNullListener() {
        setUp();
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> storage.addListener(null));
        assertEquals("listener must not be null", e.getMessage());
    }
}
