package com.algebra.lusql.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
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

/**
 * Tests for the in-memory storage engine.
 */
class InMemoryStorageTest {

    private Catalog catalog;

    private StorageEngine newStorage() {
        catalog = new Catalog();
        catalog.create(new TableSchema("users", List.of(
                new Column("id", Type.INTEGER, false),
                new Column("name", Type.TEXT, true),
                new Column("age", Type.INTEGER, true))));
        StorageEngine s = new InMemoryStorage(catalog);
        s.createTable("users");
        return s;
    }

    private static List<Object> row(Object... v) {
        return Arrays.asList(v);
    }

    @Test
    void newStoreIsEmpty() {
        assertTrue(newStorage().scan("users").isEmpty());
    }

    @Test
    void insertAndGet() {
        StorageEngine s = newStorage();
        List<List<Object>> rows = List.of(row(1L, "Ada", 30L), row(2L, "Bob", 40L), row(3L, "Cy", 50L));
        for (int i = 0; i < 3; i++) {
            RID rid = s.insert("users", rows.get(i));
            assertEquals(i, rid.slot());
        }
        for (int i = 0; i < 3; i++) {
            Optional<Row> r = s.get("users", new RID(i));
            assertTrue(r.isPresent());
            assertEquals(new RID(i), r.get().rid());
            assertEquals(rows.get(i), r.get().values());
        }
    }

    @Test
    void scanInOrder() {
        StorageEngine s = newStorage();
        s.insert("users", row(1L, "Ada", 30L));
        s.insert("users", row(2L, "Bob", 40L));
        s.insert("users", row(3L, "Cy", 50L));
        assertEquals(List.of(
                new Row(new RID(0), row(1L, "Ada", 30L)),
                new Row(new RID(1), row(2L, "Bob", 40L)),
                new Row(new RID(2), row(3L, "Cy", 50L))), s.scan("users"));
    }

    @Test
    void nullRoundTrip() {
        StorageEngine s = newStorage();
        RID rid = s.insert("users", row(1L, null, null));
        Row r = s.get("users", rid).get();
        assertNull(r.values().get(1));
        assertNull(r.values().get(2));
    }

    @Test
    void bigNumbers() {
        StorageEngine s = newStorage();
        RID a = s.insert("users", row(1000L, "Big", 100000L));
        RID b = s.insert("users", row(1000L, "Big2", 100000L));
        Row ra = s.get("users", a).get();
        Row rb = s.get("users", b).get();
        assertEquals(1000L, ra.values().get(0));
        assertEquals(ra.values().get(0), rb.values().get(0));
    }

    @Test
    void wrongNumberOfValues() {
        StorageEngine s = newStorage();
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> s.insert("users", row(1L, "Ada")));
        assertEquals("table 'users' has 3 columns but 2 values were given", e.getMessage());
        assertTrue(s.scan("users").isEmpty());
        assertEquals(0, s.insert("users", row(1L, "Ada", 30L)).slot());
    }

    @Test
    void wrongType() {
        StorageEngine s = newStorage();
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> s.insert("users", row(1L, 5L, 30L)));
        assertEquals("column 'name' expects TEXT but got Long", e.getMessage());
        e = assertThrows(IllegalArgumentException.class,
                () -> s.insert("users", row(1, "Ada", 30L)));
        assertEquals("column 'id' expects INTEGER but got Integer", e.getMessage());
        assertTrue(s.scan("users").isEmpty());
    }

    @Test
    void nullForNotNullColumn() {
        StorageEngine s = newStorage();
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> s.insert("users", row(null, "Ada", 30L)));
        assertEquals("column 'id' does not accept NULL", e.getMessage());
        assertTrue(s.scan("users").isEmpty());
    }

    @Test
    void nullValuesList() {
        StorageEngine s = newStorage();
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> s.insert("users", null));
        assertEquals("values must not be null", e.getMessage());
    }

    @Test
    void unknownTable() {
        StorageEngine s = newStorage();
        catalog.create(new TableSchema("cities", List.of(new Column("name", Type.TEXT, false))));
        List<Runnable> calls = List.of(
                () -> s.insert("ghost", row(1L)),
                () -> s.get("ghost", new RID(0)),
                () -> s.scan("ghost"),
                () -> s.dropTable("ghost"));
        for (Runnable c : calls) {
            NoSuchTableException e = assertThrows(NoSuchTableException.class, c::run);
            assertEquals("no such table 'ghost'", e.getMessage());
        }
        NoSuchTableException e = assertThrows(NoSuchTableException.class, () -> s.scan("cities"));
        assertEquals("no such table 'cities'", e.getMessage());
    }

    @Test
    void createTwiceAndNull() {
        StorageEngine s = newStorage();
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> s.createTable("users"));
        assertEquals("store for table 'users' already exists", e.getMessage());
        e = assertThrows(IllegalArgumentException.class, () -> s.createTable(null));
        assertEquals("table must not be null", e.getMessage());
    }

    @Test
    void getMissingRow() {
        StorageEngine s = newStorage();
        assertEquals(Optional.empty(), s.get("users", new RID(5)));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> s.get("users", null));
        assertEquals("rid must not be null", e.getMessage());
    }

    @Test
    void paddingAfterAlter() {
        StorageEngine s = newStorage();
        RID rid = s.insert("users", row(1L, "Ada", 30L));
        catalog.addColumn("users", new Column("email", Type.TEXT, true));
        Row r = s.get("users", rid).get();
        assertEquals(row(1L, "Ada", 30L, null), r.values());
        assertEquals(row(1L, "Ada", 30L, null), s.scan("users").get(0).values());
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> s.insert("users", row(2L, "Bob", 40L)));
        assertEquals("table 'users' has 4 columns but 3 values were given", e.getMessage());
        RID rid2 = s.insert("users", row(2L, "Bob", 40L, "bob@x.org"));
        assertEquals(row(2L, "Bob", 40L, "bob@x.org"), s.get("users", rid2).get().values());
    }

    @Test
    void copyOnInsert() {
        StorageEngine s = newStorage();
        List<Object> v = row(1L, "Ada", 30L);
        RID rid = s.insert("users", v);
        v.set(0, 99L);
        assertEquals(1L, s.get("users", rid).get().values().get(0));
    }

    @Test
    void copyOnScan() {
        StorageEngine s = newStorage();
        s.insert("users", row(1L, "Ada", 30L));
        List<Row> list1 = s.scan("users");
        list1.clear();
        assertEquals(1, s.scan("users").size());
    }

    @Test
    void dropTableRemovesRows() {
        StorageEngine s = newStorage();
        s.insert("users", row(1L, "Ada", 30L));
        s.dropTable("users");
        assertThrows(NoSuchTableException.class, () -> s.scan("users"));
        s.createTable("users");
        assertTrue(s.scan("users").isEmpty());
        assertEquals(0, s.insert("users", row(1L, "Ada", 30L)).slot());
    }

    @Test
    void tablesAreIndependent() {
        StorageEngine s = newStorage();
        catalog.create(new TableSchema("cities", List.of(new Column("name", Type.TEXT, false))));
        s.createTable("cities");
        assertEquals(0, s.insert("users", row(1L, "Ada", 30L)).slot());
        assertEquals(0, s.insert("cities", row("Zagreb")).slot());
        assertEquals(1, s.scan("users").size());
        assertEquals(row(1L, "Ada", 30L), s.scan("users").get(0).values());
        assertEquals(row("Zagreb"), s.scan("cities").get(0).values());
    }

    @Test
    void nullCatalog() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> new InMemoryStorage(null));
        assertEquals("catalog must not be null", e.getMessage());
    }
}
