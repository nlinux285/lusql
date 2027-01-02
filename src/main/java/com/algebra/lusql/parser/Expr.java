package com.algebra.lusql.parser;

/**
 * An expression node of the syntax tree. The set of kinds is closed, so a switch
 * over an Expr needs no default branch.
 */
public sealed interface Expr permits Expr.ColumnRef, Expr.Literal, Expr.BinaryExpr, Expr.IsNull {

    /** The binary operators: comparisons and the logical AND and OR. */
    enum BinaryOp { EQ, NE, LT, LE, GT, GE, AND, OR }

    /** A reference to a column, with an optional table qualifier. */
    record ColumnRef(String table, String column) implements Expr {
        public ColumnRef {
            if (column == null || column.isBlank()) {
                throw new IllegalArgumentException("column name must not be blank");
            }
            if (table != null && table.isBlank()) {
                throw new IllegalArgumentException("table qualifier must not be blank");
            }
        }
    }

    /** A literal value: null, a Long, a String or a Boolean. */
    record Literal(Object value) implements Expr {
        public Literal {
            if (value != null && !(value instanceof Long) && !(value instanceof String)
                    && !(value instanceof Boolean)) {
                throw new IllegalArgumentException("a literal must be null, a Long, a String or a Boolean");
            }
        }
    }

    /** A binary expression made of an operator and two operands. */
    record BinaryExpr(BinaryOp op, Expr left, Expr right) implements Expr {
        public BinaryExpr {
            if (op == null) {
                throw new IllegalArgumentException("op must not be null");
            }
            if (left == null) {
                throw new IllegalArgumentException("left must not be null");
            }
            if (right == null) {
                throw new IllegalArgumentException("right must not be null");
            }
        }
    }

    /** An IS NULL test, or IS NOT NULL when negated is true. */
    record IsNull(Expr operand, boolean negated) implements Expr {
        public IsNull {
            if (operand == null) {
                throw new IllegalArgumentException("operand must not be null");
            }
        }
    }
}
