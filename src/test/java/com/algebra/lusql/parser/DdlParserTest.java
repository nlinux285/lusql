package com.algebra.lusql.parser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.algebra.lusql.catalog.Column;
import com.algebra.lusql.catalog.Type;
import com.algebra.lusql.lexer.Lexer;
import com.algebra.lusql.lexer.SqlSyntaxException;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Tests for the DDL statement rules of the parser.
 */
class DdlParserTest {

    private static Statement stmt(String sql) {
        return Parser.statement(sql);
    }

    private static void expect(String sql, String message, int position) {
        SqlSyntaxException e = assertThrows(SqlSyntaxException.class, () -> Parser.statement(sql));
        assertEquals(message, e.getMessage());
        assertEquals(position, e.position());
    }

    private static Column col(String name, Type type, boolean nullable) {
        return new Column(name, type, nullable);
    }

    @Test
    void createTableBasic() {
        assertEquals(new Statement.CreateTable("users",
                List.of(col("id", Type.INTEGER, true), col("name", Type.TEXT, true))),
                stmt("CREATE TABLE users (id INTEGER, name TEXT);"));
    }

    @Test
    void notNullColumn() {
        assertEquals(new Statement.CreateTable("users",
                List.of(col("id", Type.INTEGER, false), col("name", Type.TEXT, true))),
                stmt("CREATE TABLE users (id INTEGER NOT NULL, name TEXT)"));
    }

    @Test
    void allTypesAnyCase() {
        assertEquals(new Statement.CreateTable("t", List.of(
                col("a", Type.INTEGER, true), col("b", Type.BIGINT, true),
                col("c", Type.TEXT, true), col("d", Type.BOOLEAN, true))),
                stmt("CREATE TABLE t (a integer, b BigInt, c Text, d BOOLEAN)"));
    }

    @Test
    void lowerCaseKeywordsAndWhitespace() {
        Statement expected = new Statement.CreateTable("Users", List.of(col("Id", Type.INTEGER, false)));
        assertEquals(expected, stmt("create table Users (\n  Id integer not null\n)"));
        assertEquals(expected, stmt("create table Users (\n  Id integer not null\n);"));
    }

    @Test
    void duplicateColumnsAreNotChecked() {
        assertEquals(new Statement.CreateTable("t",
                List.of(col("a", Type.INTEGER, true), col("a", Type.TEXT, true))),
                stmt("CREATE TABLE t (a INTEGER, a TEXT)"));
    }

    @Test
    void typeWordsAreOrdinaryNames() {
        assertEquals(new Statement.CreateTable("integer", List.of(col("text", Type.TEXT, true))),
                stmt("CREATE TABLE integer (text TEXT)"));
    }

    @Test
    void dropTable() {
        assertEquals(new Statement.DropTable("users", false), stmt("DROP TABLE users;"));
        assertEquals(new Statement.DropTable("users", true), stmt("DROP TABLE IF EXISTS users"));
        assertEquals(new Statement.DropTable("users", true), stmt("drop table if exists users"));
        assertEquals(new Statement.DropTable("ghost", false), stmt("DROP TABLE ghost"));
    }

    @Test
    void alterAddColumn() {
        assertEquals(new Statement.AlterAddColumn("users", col("email", Type.TEXT, true)),
                stmt("ALTER TABLE users ADD COLUMN email TEXT;"));
        assertEquals(new Statement.AlterAddColumn("users", col("email", Type.TEXT, false)),
                stmt("ALTER TABLE users ADD COLUMN email TEXT NOT NULL"));
    }

    @Test
    void exactErrors() {
        expect("CREATE TABLE users (id FOO)", "unknown type 'FOO' at position 24", 24);
        expect("create table t (a foo)", "unknown type 'foo' at position 19", 19);
        expect("CREATE TABLE users id INTEGER", "expected '(' at position 20", 20);
        expect("CREATE TABLE (id INTEGER)", "unexpected '(' at position 14", 14);
        expect("CREATE TABLE users (id INTEGER", "unexpected end of input at position 31", 31);
        expect("CREATE TABLE users ()", "unexpected ')' at position 21", 21);
        expect("CREATE TABLE users (id INTEGER,)", "unexpected ')' at position 32", 32);
        expect("CREATE TABLE users (id INTEGER name TEXT)", "expected ',' or ')' at position 32", 32);
        expect("CREATE TABLE users (id INTEGER NOT 5)", "expected NULL at position 36", 36);
        expect("CREATE TABLE users (id)", "unexpected ')' at position 23", 23);
        expect("CREATE TABLE users (from INTEGER)", "unexpected 'FROM' at position 21", 21);
        expect("CREATE TABLE", "unexpected end of input at position 13", 13);
        expect("DROP TABLE", "unexpected end of input at position 11", 11);
        expect("DROP TABLE IF users", "expected EXISTS at position 15", 15);
        expect("ALTER TABLE users ADD email TEXT", "expected COLUMN at position 23", 23);
        expect("ALTER TABLE users DROP COLUMN x", "expected ADD at position 19", 19);
        expect("ALTER TABLE users ADD COLUMN email", "unexpected end of input at position 35", 35);
    }

    @Test
    void positionOnlyErrors() {
        SqlSyntaxException a = assertThrows(SqlSyntaxException.class, () -> Parser.statement("CREATE users"));
        assertEquals(8, a.position());
        SqlSyntaxException b = assertThrows(SqlSyntaxException.class, () -> Parser.statement("DROP users"));
        assertEquals(6, b.position());
    }

    @Test
    void unknownStatementStarts() {
        expect("SELET name FROM users", "unknown statement 'SELET' at position 1", 1);
        expect("42", "unknown statement '42' at position 1", 1);
        expect(";", "unknown statement ';' at position 1", 1);
        expect("", "unexpected end of input at position 1", 1);
    }

    @Test
    void textAfterStatement() {
        expect("CREATE TABLE users (id INTEGER) extra", "unexpected 'extra' at position 33", 33);
        expect("DROP TABLE a;;", "unexpected ';' at position 14", 14);
        expect("DROP TABLE a; DROP TABLE b", "unexpected 'DROP' at position 15", 15);
    }

    @Test
    void lexerErrorsPassThrough() {
        expect("CREATE TABLE t (a #)", "unexpected character '#' at position 19", 19);
        expect("DROP TABLE 'x", "unterminated string at position 12", 12);
    }

    @Test
    void instanceMethodLeavesRest() {
        Parser parser = new Parser(Lexer.tokenize("DROP TABLE a; rest"));
        assertEquals(new Statement.DropTable("a", false), parser.parseStatement());
    }

    @Test
    void nullSql() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> Parser.statement(null));
        assertEquals("sql must not be null", e.getMessage());
    }
}
