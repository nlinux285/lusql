package com.algebra.lusql.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Tests for the Catalog class and its two exceptions.
 */
class CatalogTest {

    private static TableSchema schema(String name) {
        return new TableSchema(name, List.of(
                new Column("id", Type.INTEGER, false),
                new Column("name", Type.TEXT, true)));
    }

    @Test
    void newCatalogIsEmpty() {
        Catalog c = new Catalog();
        assertTrue(c.tables().isEmpty());
        assertFalse(c.exists("users"));
    }

    @Test
    void createThenGet() {
        Catalog c = new Catalog();
        TableSchema s = schema("users");
        c.create(s);
        assertEquals(s, c.get("users"));
        assertSame(s, c.get("users"));
        assertTrue(c.exists("users"));
        assertEquals(List.of("users"), c.tables());
    }

    @Test
    void creationOrderIsKept() {
        Catalog c = new Catalog();
        c.create(schema("users"));
        c.create(schema("cities"));
        c.create(schema("orders"));
        assertEquals(List.of("users", "cities", "orders"), c.tables());
    }

    @Test
    void duplicateCreateFailsAndKeepsOld() {
        Catalog c = new Catalog();
        TableSchema first = schema("users");
        TableSchema second = new TableSchema("users", List.of(new Column("x", Type.BOOLEAN, false)));
        c.create(first);
        TableAlreadyExistsException e =
                assertThrows(TableAlreadyExistsException.class, () -> c.create(second));
        assertEquals("table 'users' already exists", e.getMessage());
        assertEquals("users", e.table());
        assertSame(first, c.get("users"));
        assertEquals(List.of("users"), c.tables());
    }

    @Test
    void createNullFails() {
        Catalog c = new Catalog();
        c.create(schema("users"));
        IllegalArgumentException e =
                assertThrows(IllegalArgumentException.class, () -> c.create(null));
        assertEquals("schema must not be null", e.getMessage());
        assertEquals(List.of("users"), c.tables());
    }

    @Test
    void getUnknownFails() {
        Catalog c = new Catalog();
        NoSuchTableException e = assertThrows(NoSuchTableException.class, () -> c.get("ghost"));
        assertEquals("no such table 'ghost'", e.getMessage());
        assertEquals("ghost", e.table());
        assertThrows(NoSuchTableException.class, () -> c.get(null));
    }

    @Test
    void namesAreCaseSensitive() {
        Catalog c = new Catalog();
        c.create(schema("users"));
        assertFalse(c.exists("USERS"));
        assertFalse(c.exists(null));
    }

    @Test
    void dropRemovesExactlyOne() {
        Catalog c = new Catalog();
        c.create(schema("users"));
        c.create(schema("cities"));
        c.drop("users");
        assertFalse(c.exists("users"));
        assertThrows(NoSuchTableException.class, () -> c.get("users"));
        assertTrue(c.exists("cities"));
        assertEquals(List.of("cities"), c.tables());
    }

    @Test
    void dropUnknownChangesNothing() {
        Catalog c = new Catalog();
        c.create(schema("users"));
        c.create(schema("cities"));
        List<String> before = c.tables();
        assertThrows(NoSuchTableException.class, () -> c.drop("ghost"));
        assertEquals(before, c.tables());
        assertThrows(NoSuchTableException.class, () -> c.drop(null));
        assertEquals(before, c.tables());
    }

    @Test
    void dropThenCreateGoesToEnd() {
        Catalog c = new Catalog();
        c.create(schema("users"));
        c.create(schema("cities"));
        c.drop("users");
        c.create(schema("users"));
        assertEquals(List.of("cities", "users"), c.tables());
    }

    @Test
    void tablesReturnsCopy() {
        Catalog c = new Catalog();
        c.create(schema("users"));
        List<String> list = c.tables();
        assertThrows(UnsupportedOperationException.class, () -> list.add("x"));
        c.create(schema("cities"));
        assertEquals(List.of("users"), list);
        assertNotSame(list, c.tables());
    }

    @Test
    void catalogsAreIndependent() {
        Catalog a = new Catalog();
        Catalog b = new Catalog();
        a.create(schema("users"));
        assertFalse(b.exists("users"));
        assertTrue(b.tables().isEmpty());
    }
}
