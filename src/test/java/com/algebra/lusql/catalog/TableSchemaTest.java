package com.algebra.lusql.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Tests for Column, IndexDef and TableSchema.
 */
class TableSchemaTest {

    private static TableSchema users() {
        return new TableSchema("users", List.of(
                new Column("id", Type.INTEGER, false),
                new Column("name", Type.TEXT, true),
                new Column("age", Type.INTEGER, true),
                new Column("city_id", Type.INTEGER, true)));
    }

    private static String msg(Runnable r) {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, r::run);
        return e.getMessage();
    }

    @Test
    void indexOfPositions() {
        TableSchema s = users();
        assertEquals(0, s.indexOf("id"));
        assertEquals(1, s.indexOf("name"));
        assertEquals(2, s.indexOf("age"));
        assertEquals(3, s.indexOf("city_id"));
    }

    @Test
    void orderIsKept() {
        TableSchema s = users();
        String[] expected = {"id", "name", "age", "city_id"};
        assertEquals(4, s.columns().size());
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], s.columns().get(i).name());
        }
        assertEquals("users", s.name());
        assertTrue(s.indexDefs().isEmpty());
    }

    @Test
    void unknownColumn() {
        TableSchema s = users();
        NoSuchColumnException e = assertThrows(NoSuchColumnException.class, () -> s.indexOf("email"));
        assertEquals("table 'users' has no column 'email'", e.getMessage());
        assertEquals("users", e.table());
        assertEquals("email", e.column());
        assertThrows(NoSuchColumnException.class, () -> s.indexOf(null));
        assertThrows(NoSuchColumnException.class, () -> s.indexOf("AGE"));
    }

    @Test
    void duplicateColumnNames() {
        assertEquals("duplicate column name 'a'", msg(() -> new TableSchema("t", List.of(
                new Column("a", Type.INTEGER, true), new Column("a", Type.INTEGER, true)))));
        assertEquals("duplicate column name 'a'", msg(() -> new TableSchema("t", List.of(
                new Column("a", Type.INTEGER, true), new Column("a", Type.TEXT, false)))));
    }

    @Test
    void badColumnLists() {
        assertEquals("a table needs at least one column", msg(() -> new TableSchema("t", List.of())));
        assertEquals("a table needs at least one column", msg(() -> new TableSchema("t", null)));
        List<Column> withNull = new ArrayList<>();
        withNull.add(new Column("a", Type.INTEGER, true));
        withNull.add(null);
        assertEquals("a column must not be null", msg(() -> new TableSchema("t", withNull)));
    }

    @Test
    void badTableName() {
        List<Column> cols = List.of(new Column("a", Type.INTEGER, true));
        assertEquals("table name must not be blank", msg(() -> new TableSchema("", cols)));
        assertEquals("table name must not be blank", msg(() -> new TableSchema("  ", cols)));
        assertEquals("table name must not be blank", msg(() -> new TableSchema(null, cols)));
    }

    @Test
    void columnRecord() {
        assertEquals("column name must not be blank", msg(() -> new Column(null, Type.TEXT, true)));
        assertEquals("column name must not be blank", msg(() -> new Column("", Type.TEXT, true)));
        assertEquals("column name must not be blank", msg(() -> new Column("   ", Type.TEXT, true)));
        assertEquals("column type must not be null", msg(() -> new Column("x", null, true)));
        Column c = new Column("x", Type.TEXT, true);
        assertTrue(c.nullable());
        assertEquals(Type.TEXT, c.type());
        assertEquals(new Column("x", Type.TEXT, true), c);
    }

    @Test
    void immutability() {
        List<Column> src = new ArrayList<>();
        src.add(new Column("a", Type.INTEGER, true));
        TableSchema s = new TableSchema("t", src);
        src.add(new Column("b", Type.TEXT, true));
        assertEquals(1, s.columns().size());
        assertThrows(UnsupportedOperationException.class,
                () -> s.columns().add(new Column("c", Type.TEXT, true)));
        assertThrows(UnsupportedOperationException.class,
                () -> s.indexDefs().add(new IndexDef("i", "a", "hash")));
    }

    @Test
    void indexDefinitions() {
        List<Column> cols = users().columns();
        TableSchema s = new TableSchema("users", cols, List.of(new IndexDef("idx_age", "age", "hash")));
        assertEquals(1, s.indexDefs().size());
        assertEquals("age", s.indexDefs().get(0).column());
        assertEquals("index 'idx_x' refers to the unknown column 'x'", msg(() ->
                new TableSchema("users", cols, List.of(new IndexDef("idx_x", "x", "hash")))));
        assertEquals("duplicate index name 'idx_age'", msg(() ->
                new TableSchema("users", cols, List.of(
                        new IndexDef("idx_age", "age", "hash"),
                        new IndexDef("idx_age", "name", "hash")))));
        assertTrue(new TableSchema("users", cols, null).indexDefs().isEmpty());
        assertEquals("index name must not be blank", msg(() -> new IndexDef(" ", "age", "hash")));
        assertEquals("index column must not be blank", msg(() -> new IndexDef("i", null, "hash")));
        assertEquals("index kind must not be blank", msg(() -> new IndexDef("i", "age", "")));
    }

    @Test
    void equality() {
        assertEquals(users(), users());
        assertEquals(users().hashCode(), users().hashCode());
        TableSchema swapped = new TableSchema("users", List.of(
                new Column("name", Type.TEXT, true),
                new Column("id", Type.INTEGER, false),
                new Column("age", Type.INTEGER, true),
                new Column("city_id", Type.INTEGER, true)));
        assertNotEquals(users(), swapped);
    }
}
