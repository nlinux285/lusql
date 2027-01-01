package com.algebra.lusql.catalog;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Tests for the column type enum.
 */
class TypeTest {

    @Test
    void valuesAreInExpectedOrder() {
        assertArrayEquals(
                new Type[] {Type.INTEGER, Type.BIGINT, Type.TEXT, Type.BOOLEAN},
                Type.values());
        assertEquals(4, Type.values().length);
    }

    @Test
    void carrierIsCorrect() {
        assertEquals(Long.class, Type.INTEGER.carrier());
        assertEquals(Long.class, Type.BIGINT.carrier());
        assertEquals(String.class, Type.TEXT.carrier());
        assertEquals(Boolean.class, Type.BOOLEAN.carrier());
    }

    @Test
    void rightCarrierIsAccepted() {
        assertTrue(Type.INTEGER.accepts(42L));
        assertTrue(Type.INTEGER.accepts(0L));
        assertTrue(Type.INTEGER.accepts(-7L));
        assertTrue(Type.BIGINT.accepts(Long.MAX_VALUE));
        assertTrue(Type.BIGINT.accepts(Long.MIN_VALUE));
        assertTrue(Type.TEXT.accepts("hello"));
        assertTrue(Type.TEXT.accepts(""));
        assertTrue(Type.BOOLEAN.accepts(true));
        assertTrue(Type.BOOLEAN.accepts(false));
    }

    @Test
    void wrongCarrierIsRejected() {
        assertFalse(Type.INTEGER.accepts("hello"));
        assertFalse(Type.INTEGER.accepts(Integer.valueOf(5)));
        assertFalse(Type.INTEGER.accepts(1.5));
        assertFalse(Type.INTEGER.accepts(true));
        assertFalse(Type.BIGINT.accepts("9"));
        assertFalse(Type.TEXT.accepts(42L));
        assertFalse(Type.TEXT.accepts(true));
        assertFalse(Type.BOOLEAN.accepts("true"));
        assertFalse(Type.BOOLEAN.accepts(1L));
    }

    @Test
    void nullIsAcceptedByEveryType() {
        for (Type type : Type.values()) {
            assertTrue(type.accepts(null), type + " must accept null");
        }
    }

    @Test
    void integerAndBigintBehaveTheSame() {
        assertTrue(Type.INTEGER.accepts(42L));
        assertTrue(Type.BIGINT.accepts(42L));
        assertTrue(Type.INTEGER.accepts(Long.MAX_VALUE));
        assertTrue(Type.BIGINT.accepts(Long.MAX_VALUE));
        assertFalse(Type.INTEGER.accepts("x"));
        assertFalse(Type.BIGINT.accepts("x"));
    }
}
