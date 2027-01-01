package com.algebra.lusql.catalog;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Tests for Catalog.addColumn (ALTER TABLE ... ADD COLUMN).
 */
class CatalogAlterTest {

    private static TableSchema users() {
        return new TableSchema("users", List.of(
                new Column("id", Type.INTEGER, false),
                new Column("name", Type.TEXT, true)));
    }

    private static Catalog catalogWithUsers() {
        Catalog c = new Catalog();
        c.create(users());
        return c;
    }

    private static List<String> names(TableSchema s) {
        return s.columns().stream().map(Column::name).toList();
    }

    @Test
    void appendsColumnAtEnd() {
        Catalog c = catalogWithUsers();
        c.addColumn("users", new Column("email", Type.TEXT, true));
        TableSchema s = c.get("users");
        assertEquals(List.of("id", "name", "email"), names(s));
        assertEquals(2, s.indexOf("email"));
        assertEquals(0, s.indexOf("id"));
        assertEquals(1, s.indexOf("name"));
        assertEquals(3, s.columns().size());
    }

    @Test
    void orderKeptOverSeveralAdditions() {
        Catalog c = new Catalog();
        c.create(new TableSchema("t", List.of(new Column("a", Type.INTEGER, true))));
        assertEquals(1, c.get("t").columns().size());
        c.addColumn("t", new Column("b", Type.TEXT, true));
        assertEquals(2, c.get("t").columns().size());
        c.addColumn("t", new Column("c", Type.TEXT, true));
        assertEquals(3, c.get("t").columns().size());
        assertEquals(List.of("a", "b", "c"), names(c.get("t")));
    }

    @Test
    void earlierSchemaObjectsUnchanged() {
        Catalog c = catalogWithUsers();
        TableSchema before = c.get("users");
        c.addColumn("users", new Column("email", Type.TEXT, true));
        assertEquals(2, before.columns().size());
        assertNotSame(before, c.get("users"));
        assertEquals(3, c.get("users").columns().size());
    }

    @Test
    void unknownTable() {
        Catalog c = catalogWithUsers();
        List<String> tablesBefore = c.tables();
        Column col = new Column("email", Type.TEXT, true);
        NoSuchTableException e = assertThrows(NoSuchTableException.class, () -> c.addColumn("ghost", col));
        assertEquals("no such table 'ghost'", e.getMessage());
        assertEquals(tablesBefore, c.tables());
        assertThrows(NoSuchTableException.class, () -> c.addColumn(null, col));
    }

    @Test
    void duplicateName() {
        Catalog c = catalogWithUsers();
        TableSchema before = c.get("users");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> c.addColumn("users", new Column("name", Type.INTEGER, true)));
        assertEquals("duplicate column name 'name'", e.getMessage());
        assertSame(before, c.get("users"));
        IllegalArgumentException e2 = assertThrows(IllegalArgumentException.class,
                () -> c.addColumn("users", new Column("name", Type.TEXT, true)));
        assertEquals("duplicate column name 'name'", e2.getMessage());
        assertSame(before, c.get("users"));
    }

    @Test
    void namesAreExact() {
        Catalog c = catalogWithUsers();
        c.addColumn("users", new Column("NAME", Type.TEXT, true));
        assertEquals(3, c.get("users").columns().size());
    }

    @Test
    void notNullColumnRefused() {
        Catalog c = catalogWithUsers();
        TableSchema before = c.get("users");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> c.addColumn("users", new Column("email", Type.TEXT, false)));
        assertEquals("a column added later must allow NULL: 'email'", e.getMessage());
        assertSame(before, c.get("users"));
    }

    @Test
    void nullColumn() {
        Catalog c = catalogWithUsers();
        TableSchema before = c.get("users");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> c.addColumn("users", null));
        assertEquals("column must not be null", e.getMessage());
        assertSame(before, c.get("users"));
        assertThrows(IllegalArgumentException.class, () -> c.addColumn("ghost", null));
    }

    @Test
    void otherTablesUntouchedAndOrderKept() {
        Catalog c = new Catalog();
        c.create(users());
        c.create(new TableSchema("cities", List.of(new Column("id", Type.INTEGER, false))));
        c.create(new TableSchema("orders", List.of(new Column("id", Type.INTEGER, false))));
        TableSchema cities = c.get("cities");
        TableSchema orders = c.get("orders");
        c.addColumn("users", new Column("email", Type.TEXT, true));
        assertEquals(List.of("users", "cities", "orders"), c.tables());
        assertSame(cities, c.get("cities"));
        assertSame(orders, c.get("orders"));
    }

    @Test
    void indexDefinitionsKept() {
        Catalog c = new Catalog();
        IndexDef idx = new IndexDef("idx_name", "name", "hash");
        c.create(new TableSchema("t", List.of(
                new Column("id", Type.INTEGER, false),
                new Column("name", Type.TEXT, true)), List.of(idx)));
        c.addColumn("t", new Column("extra", Type.TEXT, true));
        assertEquals(List.of(idx), c.get("t").indexDefs());
    }

    @Test
    void newColumnKeepsTypeAndNullability() {
        Catalog c = catalogWithUsers();
        Column active = new Column("active", Type.BOOLEAN, true);
        c.addColumn("users", active);
        List<Column> cols = c.get("users").columns();
        assertEquals(active, cols.get(cols.size() - 1));
    }

    @Test
    void alterAfterFailedAlter() {
        Catalog c = catalogWithUsers();
        assertThrows(IllegalArgumentException.class,
                () -> c.addColumn("users", new Column("name", Type.TEXT, true)));
        c.addColumn("users", new Column("email", Type.TEXT, true));
        assertEquals(List.of("id", "name", "email"), names(c.get("users")));
    }
}
