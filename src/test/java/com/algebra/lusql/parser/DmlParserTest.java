package com.algebra.lusql.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.algebra.lusql.lexer.Lexer;
import com.algebra.lusql.lexer.SqlSyntaxException;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Tests for the INSERT, UPDATE, DELETE and single-table SELECT rules of the parser.
 */
class DmlParserTest {

    private static Statement stmt(String sql) {
        return Parser.statement(sql);
    }

    private static void expect(String sql, String message, int position) {
        SqlSyntaxException e = assertThrows(SqlSyntaxException.class, () -> Parser.statement(sql));
        assertEquals(message, e.getMessage());
        assertEquals(position, e.position());
    }

    private static Expr col(String name) {
        return new Expr.ColumnRef(null, name);
    }

    private static Expr lit(Object v) {
        return new Expr.Literal(v);
    }

    private static Expr bin(Expr.BinaryOp op, Expr l, Expr r) {
        return new Expr.BinaryExpr(op, l, r);
    }

    private static Statement.TableRef table(String name) {
        return new Statement.TableRef(name, null);
    }

    @Test
    void insertSimple() {
        assertEquals(new Statement.Insert("users", List.of(), List.of(List.of(lit(1L), lit("Ada")))),
                stmt("INSERT INTO users VALUES (1, 'Ada');"));
    }

    @Test
    void insertColumnsAndManyRows() {
        assertEquals(new Statement.Insert("users", List.of("id", "name"),
                List.of(List.of(lit(1L), lit("Ada")), List.of(lit(2L), lit(null)),
                        List.of(lit(-3L), lit("it's")))),
                stmt("INSERT INTO users (id, name) VALUES (1, 'Ada'), (2, NULL), (-3, 'it''s')"));
    }

    @Test
    void insertLowerCase() {
        assertEquals(new Statement.Insert("t", List.of(), List.of(List.of(lit(true)))),
                stmt("insert into t values (true)"));
    }

    @Test
    void updateCases() {
        assertEquals(new Statement.Update("users", List.of(new Statement.Assignment("age", lit(31L))),
                bin(Expr.BinaryOp.EQ, col("id"), lit(1L))),
                stmt("UPDATE users SET age = 31 WHERE id = 1;"));

        Statement.Update two = (Statement.Update) stmt("UPDATE users SET age = 31, name = 'Bob'");
        assertEquals(List.of(new Statement.Assignment("age", lit(31L)),
                new Statement.Assignment("name", lit("Bob"))), two.assignments());
        assertNull(two.where());

        Statement.Update prec = (Statement.Update) stmt("UPDATE t SET a = 1 WHERE b = 2 OR c = 3 AND d = 4");
        assertEquals(bin(Expr.BinaryOp.OR, bin(Expr.BinaryOp.EQ, col("b"), lit(2L)),
                bin(Expr.BinaryOp.AND, bin(Expr.BinaryOp.EQ, col("c"), lit(3L)),
                        bin(Expr.BinaryOp.EQ, col("d"), lit(4L)))), prec.where());

        Statement.Update colValue = (Statement.Update) stmt("UPDATE t SET a = b");
        assertEquals(col("b"), colValue.assignments().get(0).value());
    }

    @Test
    void deleteCases() {
        assertEquals(new Statement.Delete("users", bin(Expr.BinaryOp.EQ, col("id"), lit(2L))),
                stmt("DELETE FROM users WHERE id = 2;"));
        assertEquals(new Statement.Delete("users", null), stmt("DELETE FROM users"));
        assertEquals(new Statement.Delete("users", bin(Expr.BinaryOp.AND,
                bin(Expr.BinaryOp.GT, col("age"), lit(30L)),
                bin(Expr.BinaryOp.EQ, col("name"), lit("Ada")))),
                stmt("delete from users where age > 30 and name = 'Ada'"));
    }

    @Test
    void selectCases() {
        assertEquals(new Statement.Select(false, List.of(new Expr.ColumnRef(null, "name")), table("users"),
                List.of(), bin(Expr.BinaryOp.GT, col("age"), lit(30L))),
                stmt("SELECT name FROM users WHERE age > 30;"));
        assertEquals(new Statement.Select(true, List.of(), table("users"), List.of(), null),
                stmt("SELECT * FROM users"));
        assertEquals(new Statement.Select(false,
                List.of(new Expr.ColumnRef(null, "id"), new Expr.ColumnRef(null, "name")),
                table("users"), List.of(), null),
                stmt("SELECT id, name FROM users"));
        assertEquals(new Statement.Select(false, List.of(new Expr.ColumnRef("u", "name")),
                table("users"), List.of(), null),
                stmt("SELECT u.name FROM users"));
        assertEquals(new Statement.Select(false, List.of(new Expr.ColumnRef(null, "foo")),
                table("bar"), List.of(), null),
                stmt("SELECT foo FROM bar"));
        assertEquals(new Statement.Select(true, List.of(), table("users"), List.of(),
                bin(Expr.BinaryOp.GE, col("age"), lit(18L))),
                stmt("select * from users where age >= 18"));
        assertEquals(new Statement.Select(true, List.of(), table("users"), List.of(),
                new Expr.IsNull(col("email"), true)),
                stmt("SELECT * FROM users WHERE email IS NOT NULL"));
    }

    @Test
    void whitespaceIsFine() {
        assertEquals(stmt("SELECT name FROM users;"),
                stmt("SELECT\n  name\nFROM\n  users\n;"));
    }

    @Test
    void selectErrors() {
        expect("SELECT name users", "expected FROM at position 13", 13);
        expect("SELECT FROM users", "unexpected 'FROM' at position 8", 8);
        expect("SELECT", "unexpected end of input at position 7", 7);
        expect("SELECT name FROM", "unexpected end of input at position 17", 17);
        expect("SELECT name FROM users WHERE", "unexpected end of input at position 29", 29);
        expect("SELECT * name FROM users", "expected FROM at position 10", 10);
        expect("SELECT name, FROM users", "unexpected 'FROM' at position 14", 14);
        expect("SELECT name FROM users 5", "unexpected '5' at position 24", 24);
    }

    @Test
    void insertErrors() {
        expect("INSERT users VALUES (1)", "expected INTO at position 8", 8);
        expect("INSERT INTO users (1)", "unexpected '1' at position 20", 20);
        expect("INSERT INTO users (id name) VALUES (1)", "expected ',' or ')' at position 23", 23);
        expect("INSERT INTO users VALUES", "unexpected end of input at position 25", 25);
        expect("INSERT INTO users VALUES 1", "expected '(' at position 26", 26);
        expect("INSERT INTO users VALUES ()", "unexpected ')' at position 27", 27);
        expect("INSERT INTO users VALUES (1,)", "unexpected ')' at position 29", 29);
        expect("INSERT INTO users VALUES (1 2)", "expected ',' or ')' at position 29", 29);
        expect("INSERT INTO users VALUES (1), ", "unexpected end of input at position 31", 31);
    }

    @Test
    void updateAndDeleteErrors() {
        expect("UPDATE users age = 1", "expected SET at position 14", 14);
        expect("UPDATE users SET age 1", "expected '=' at position 22", 22);
        expect("UPDATE users SET age =", "unexpected end of input at position 23", 23);
        expect("UPDATE users SET", "unexpected end of input at position 17", 17);
        expect("UPDATE users SET age = 1 WHERE", "unexpected end of input at position 31", 31);
        expect("UPDATE users SET age = 1,", "unexpected end of input at position 26", 26);
        expect("DELETE users", "expected FROM at position 8", 8);
        expect("DELETE FROM", "unexpected end of input at position 12", 12);
        expect("DELETE FROM users WHERE", "unexpected end of input at position 24", 24);
        expect("DELETE FROM users 5", "unexpected '5' at position 19", 19);
    }

    @Test
    void secondStatementIsError() {
        expect("SELECT * FROM users; SELECT * FROM users", "unexpected 'SELECT' at position 22", 22);
    }

    @Test
    void lexerErrorsPassThrough() {
        expect("SELECT name FROM users WHERE name = 'x", "unterminated string at position 37", 37);
    }

    @Test
    void oldRulesStillWork() {
        assertEquals(new Statement.DropTable("a", false), stmt("DROP TABLE a"));
        expect("SELET name FROM users", "unknown statement 'SELET' at position 1", 1);
    }

    @Test
    void instanceMethodLeavesTheRest() {
        Parser parser = new Parser(Lexer.tokenize("DELETE FROM t; rest"));
        Statement result = assertDoesNotThrow(parser::parseStatement);
        assertEquals(new Statement.Delete("t", null), result);
    }
}
