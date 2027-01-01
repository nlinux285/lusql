package com.algebra.lusql.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Contract tests for the storage promises: RID, Row, NoSuchRowException and StorageEngine. */
class StorageContractTest {

    @Test
    void ridKeepsSlot() {
        assertEquals(7L, new RID(7).slot());
    }

    @Test
    void ridEqualityByValueForBigNumbers() {
        assertEquals(new RID(1000L), new RID(1000L));
        assertEquals(new RID(1000L).hashCode(), new RID(1000L).hashCode());
        assertNotEquals(new RID(1000L), new RID(1001L));
    }

    @Test
    void ridRejectsNegativeSlot() {
        IllegalArgumentException e =
                assertThrows(IllegalArgumentException.class, () -> new RID(-1));
        assertEquals("slot must not be negative", e.getMessage());
        assertEquals(0L, new RID(0).slot());
    }

    @Test
    void rowKeepsRidAndValues() {
        Row row = new Row(new RID(3), List.of(1L, "Ada"));
        assertEquals(new RID(3), row.rid());
        assertEquals(List.of(1L, "Ada"), row.values());
    }

    @Test
    void rowValuesMayHoldNull() {
        Row row = new Row(new RID(0), Arrays.asList(1L, null, "Ada"));
        assertEquals(Arrays.asList(1L, null, "Ada"), row.values());
        assertNull(row.values().get(1));
    }

    @Test
    void rowValuesAreUnmodifiable() {
        Row row = new Row(new RID(0), List.of(1L));
        assertThrows(UnsupportedOperationException.class, () -> row.values().add(2L));
    }

    @Test
    void rowCopiesValues() {
        List<Object> source = new ArrayList<>();
        source.add(1L);
        Row row = new Row(new RID(0), source);
        source.add(2L);
        assertEquals(List.of(1L), row.values());
    }

    @Test
    void rowRejectsNulls() {
        IllegalArgumentException e1 =
                assertThrows(IllegalArgumentException.class, () -> new Row(null, List.of()));
        assertEquals("rid must not be null", e1.getMessage());
        IllegalArgumentException e2 =
                assertThrows(IllegalArgumentException.class, () -> new Row(new RID(0), null));
        assertEquals("values must not be null", e2.getMessage());
    }

    @Test
    void rowEquality() {
        assertEquals(new Row(new RID(1), List.of(1L, "a")), new Row(new RID(1), List.of(1L, "a")));
        assertNotEquals(new Row(new RID(1), List.of(1L)), new Row(new RID(2), List.of(1L)));
    }

    @Test
    void noSuchRowExceptionDetails() {
        NoSuchRowException e = new NoSuchRowException("users", new RID(7));
        assertEquals("no row at slot 7 in table 'users'", e.getMessage());
        assertEquals("users", e.table());
        assertEquals(new RID(7), e.rid());
        assertInstanceOf(RuntimeException.class, e);
    }

    @Test
    void storageEngineShape() {
        assertTrue(StorageEngine.class.isInterface());
        Map<String, Class<?>> actual = new HashMap<>();
        for (Method m : StorageEngine.class.getDeclaredMethods()) {
            actual.put(m.getName(), m.getReturnType());
        }
        assertEquals(
                Map.of(
                        "createTable", void.class,
                        "dropTable", void.class,
                        "insert", RID.class,
                        "get", Optional.class,
                        "delete", boolean.class,
                        "update", void.class,
                        "scan", List.class),
                actual);
    }
}
