package com.algebra.lusql.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.algebra.lusql.lexer.Lexer;
import com.algebra.lusql.lexer.SqlSyntaxException;
import com.algebra.lusql.lexer.Token;
import com.algebra.lusql.lexer.TokenType;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Tests for the expression rules of the Parser, with many explicit
 * precedence cases.
 */
class ExpressionParserTest {

    private static Expr col(String name) {
        return new Expr.ColumnRef(null, name);
    }

    private static Expr lit(Object v) {
        return new Expr.Literal(v);
    }

    private static Expr bin(Expr.BinaryOp op, Expr l, Expr r) {
        return new Expr.BinaryExpr(op, l, r);
    }

    private static void expect(String sql, String message, int position) {
        SqlSyntaxException e = assertThrows(SqlSyntaxException.class, () -> Parser.expression(sql));
        assertEquals(message, e.getMessage());
        assertEquals(position, e.position());
    }

    private static Expr p(String sql) {
        return Parser.expression(sql);
    }

    @Test
    void literals() {
        assertEquals(lit(30L), p("30"));
        assertEquals(lit(-5L), p("-5"));
        assertEquals(lit("Ada"), p("'Ada'"));
        assertEquals(lit(true), p("true"));
        assertEquals(lit(false), p("FALSE"));
        assertEquals(lit(null), p("NULL"));
        assertEquals(lit("it's"), p("'it''s'"));
    }

    @Test
    void columns() {
        assertEquals(col("age"), p("age"));
        assertEquals(col("Age"), p("Age"));
        assertEquals(new Expr.ColumnRef("u", "name"), p("u.name"));
        assertEquals(col("age"), p("  age  "));
    }

    @Test
    void comparisons() {
        assertEquals(bin(Expr.BinaryOp.EQ, col("a"), lit(1L)), p("a = 1"));
        assertEquals(bin(Expr.BinaryOp.NE, col("a"), lit(1L)), p("a <> 1"));
        assertEquals(bin(Expr.BinaryOp.LT, col("a"), lit(1L)), p("a < 1"));
        assertEquals(bin(Expr.BinaryOp.LE, col("a"), lit(1L)), p("a <= 1"));
        assertEquals(bin(Expr.BinaryOp.GT, col("a"), lit(1L)), p("a > 1"));
        assertEquals(bin(Expr.BinaryOp.GE, col("a"), lit(1L)), p("a >= 1"));
    }

    @Test
    void andOr() {
        assertEquals(bin(Expr.BinaryOp.AND, col("a"), col("b")), p("a AND b"));
        assertEquals(bin(Expr.BinaryOp.OR, col("a"), col("b")), p("a OR b"));
        assertEquals(bin(Expr.BinaryOp.AND, col("a"), col("b")), p("a and b"));
    }

    @Test
    void precedence() {
        Expr a = col("a");
        Expr b = col("b");
        Expr c = col("c");
        assertEquals(bin(Expr.BinaryOp.OR, a, bin(Expr.BinaryOp.AND, b, c)), p("a OR b AND c"));
        assertEquals(bin(Expr.BinaryOp.OR, bin(Expr.BinaryOp.AND, a, b), c), p("a AND b OR c"));
        assertEquals(
                bin(Expr.BinaryOp.OR,
                        bin(Expr.BinaryOp.EQ, a, lit(1L)),
                        bin(Expr.BinaryOp.AND,
                                bin(Expr.BinaryOp.EQ, b, lit(2L)),
                                bin(Expr.BinaryOp.EQ, c, lit(3L)))),
                p("a = 1 OR b = 2 AND c = 3"));
        assertEquals(
                bin(Expr.BinaryOp.AND,
                        bin(Expr.BinaryOp.GT, col("age"), lit(30L)),
                        bin(Expr.BinaryOp.EQ, col("name"), lit("Ada"))),
                p("age > 30 AND name = 'Ada'"));
    }

    @Test
    void leftAssociativity() {
        Expr a = col("a");
        Expr b = col("b");
        Expr c = col("c");
        Expr d = col("d");
        assertEquals(bin(Expr.BinaryOp.AND, bin(Expr.BinaryOp.AND, a, b), c), p("a AND b AND c"));
        assertEquals(bin(Expr.BinaryOp.OR, bin(Expr.BinaryOp.OR, a, b), c), p("a OR b OR c"));
        assertEquals(
                bin(Expr.BinaryOp.OR, bin(Expr.BinaryOp.OR, a, b), bin(Expr.BinaryOp.AND, c, d)),
                p("a OR b OR c AND d"));
    }

    @Test
    void parentheses() {
        Expr a = col("a");
        Expr b = col("b");
        Expr c = col("c");
        assertEquals(bin(Expr.BinaryOp.AND, bin(Expr.BinaryOp.OR, a, b), c), p("(a OR b) AND c"));
        assertEquals(bin(Expr.BinaryOp.AND, a, bin(Expr.BinaryOp.OR, b, c)), p("a AND (b OR c)"));
        assertEquals(a, p("((a))"));
        assertEquals(bin(Expr.BinaryOp.EQ, a, lit(1L)), p("(a = 1)"));
    }

    @Test
    void isNull() {
        Expr a = col("a");
        Expr b = col("b");
        assertEquals(new Expr.IsNull(a, false), p("a IS NULL"));
        assertEquals(new Expr.IsNull(a, true), p("a IS NOT NULL"));
        assertEquals(new Expr.IsNull(a, true), p("a is not null"));
        assertEquals(
                bin(Expr.BinaryOp.AND, new Expr.IsNull(a, false), new Expr.IsNull(b, true)),
                p("a IS NULL AND b IS NOT NULL"));
        assertEquals(
                new Expr.IsNull(bin(Expr.BinaryOp.EQ, a, lit(1L)), false),
                p("a = 1 IS NULL"));
        assertEquals(new Expr.IsNull(lit(null), false), p("NULL IS NULL"));
    }

    @Test
    void booleanLiteralOperand() {
        assertEquals(bin(Expr.BinaryOp.AND, col("a"), lit(true)), p("a AND TRUE"));
    }

    @Test
    void syntaxErrors() {
        expect("", "unexpected end of input at position 1", 1);
        expect("age >", "unexpected end of input at position 6", 6);
        expect("a AND", "unexpected end of input at position 6", 6);
        expect("AND a", "unexpected 'AND' at position 1", 1);
        expect("a OR OR b", "unexpected 'OR' at position 6", 6);
        expect("a = = b", "unexpected '=' at position 5", 5);
        expect(")", "unexpected ')' at position 1", 1);
        expect("(a = 1", "expected ')' at position 7", 7);
        expect("(a = 1 b", "expected ')' at position 8", 8);
        expect("a b", "unexpected 'b' at position 3", 3);
        expect("a, b", "unexpected ',' at position 2", 2);
        expect("a IS 5", "expected NULL at position 6", 6);
        expect("a IS NOT 5", "expected NULL at position 10", 10);
        expect("a IS", "expected NULL at position 5", 5);
        expect("u.", "expected a column name after '.' at position 3", 3);
        expect("u.1", "expected a column name after '.' at position 3", 3);
        expect("NOT a", "unexpected 'NOT' at position 1", 1);
        expect("SELECT", "unexpected 'SELECT' at position 1", 1);
    }

    @Test
    void lexerErrorsPassThrough() {
        expect("a = 'abc", "unterminated string at position 5", 5);
        expect("a # b", "unexpected character '#' at position 3", 3);
    }

    @Test
    void nestingLimit() {
        assertEquals(lit(1L), p("(".repeat(100) + "1" + ")".repeat(100)));
        expect("(".repeat(101) + "1" + ")".repeat(101),
                "expression nested too deeply at position 101", 101);
    }

    @Test
    void parserClass() {
        assertEquals(bin(Expr.BinaryOp.EQ, col("a"), lit(1L)),
                new Parser(Lexer.tokenize("a = 1")).parseExpression());
        IllegalArgumentException e1 =
                assertThrows(IllegalArgumentException.class, () -> new Parser(null));
        assertEquals("tokens must not be null", e1.getMessage());
        IllegalArgumentException e2 =
                assertThrows(IllegalArgumentException.class, () -> new Parser(List.of()));
        assertEquals("tokens must end with EOF", e2.getMessage());
        IllegalArgumentException e3 = assertThrows(IllegalArgumentException.class,
                () -> new Parser(List.of(new Token(TokenType.KEYWORD, "SELECT", 1))));
        assertEquals("tokens must end with EOF", e3.getMessage());
        IllegalArgumentException e4 =
                assertThrows(IllegalArgumentException.class, () -> Parser.expression(null));
        assertEquals("sql must not be null", e4.getMessage());
        Parser rest = new Parser(Lexer.tokenize("a = 1 , b"));
        assertEquals(bin(Expr.BinaryOp.EQ, col("a"), lit(1L)), rest.parseExpression());
    }

    @Test
    void longChainDoesNotOverflow() {
        Expr result = Parser.expression(String.join(" AND ", Collections.nCopies(2000, "a")));
        assertInstanceOf(Expr.BinaryExpr.class, result);
    }
}
