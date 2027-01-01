package com.algebra.lusql.catalog;

/**
 * The closed set of column types of the database.
 *
 * <p>Each type has a carrier class: the Java class in which the values of
 * that type are stored. INTEGER and BIGINT use Long, TEXT uses String and
 * BOOLEAN uses Boolean.
 */
public enum Type {
    INTEGER(Long.class),
    BIGINT(Long.class),
    TEXT(String.class),
    BOOLEAN(Boolean.class);

    private final Class<?> carrier;

    Type(Class<?> carrier) {
        this.carrier = carrier;
    }

    /**
     * Returns the carrier class of this type, that is the Java class in
     * which the values of this type are stored.
     *
     * @return the carrier class
     */
    public Class<?> carrier() {
        return carrier;
    }

    /**
     * Tells whether a value fits this type. NULL (a Java null) means
     * "no value" and any column can hold it, so it is always accepted.
     * Any other value is accepted only if it is an instance of the carrier
     * class of this type. For example an INTEGER column accepts a Long but
     * rejects an Integer or a String.
     *
     * @param value the value to check, may be null
     * @return true if the value fits this type, false otherwise
     */
    public boolean accepts(Object value) {
        return value == null || carrier.isInstance(value);
    }
}
