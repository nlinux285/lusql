package com.algebra.lusql.lexer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Tests for the lexer, the token record and the syntax exception.
 */
class LexerTest {

    private static List<TokenType> types(String sql) {
        return Lexer.tokenize(sql).stream().map(Token::type).collect(Collectors.toList());
    }

    private static List<String> texts(String sql) {
        return Lexer.tokenize(sql).stream().map(Token::text).collect(Collectors.toList());
    }

    private static List<Integer> positions(String sql) {
        return Lexer.tokenize(sql).stream().map(Token::position).collect(Collectors.toList());
    }

    @Test
    void emptyAndBlank() {
        List<Token> t = Lexer.tokenize("");
        assertEquals(1, t.size());
        assertEquals(new Token(TokenType.EOF, "", 1), t.get(0));
        assertEquals(List.of(new Token(TokenType.EOF, "", 4)), Lexer.tokenize("   "));
    }

    @Test
    void simpleSelect() {
        String sql = "SELECT name FROM users";
        assertEquals(List.of(TokenType.KEYWORD, TokenType.IDENTIFIER, TokenType.KEYWORD,
                TokenType.IDENTIFIER, TokenType.EOF), types(sql));
        assertEquals(List.of("SELECT", "name", "FROM", "users", ""), texts(sql));
        assertEquals(List.of(1, 8, 13, 18, 23), positions(sql));
    }

    @Test
    void caseHandling() {
        assertEquals(List.of("SELECT", ""), texts("select"));
        assertEquals(TokenType.KEYWORD, types("SeLeCt").get(0));
        assertEquals("SELECT", texts("SeLeCt").get(0));
        assertEquals(TokenType.IDENTIFIER, types("Users").get(0));
        assertEquals(List.of("users", "USERS", ""), texts("users USERS"));
    }

    @Test
    void lookAlikesAreIdentifiers() {
        for (String w : List.of("order", "selected", "select_id", "_x1", "from2", "nullable")) {
            assertEquals(List.of(TokenType.IDENTIFIER, TokenType.EOF), types(w), w);
        }
    }

    @Test
    void comparisonWithInteger() {
        String sql = "age >= 30";
        assertEquals(List.of(TokenType.IDENTIFIER, TokenType.GE, TokenType.INTEGER, TokenType.EOF), types(sql));
        assertEquals(List.of("age", ">=", "30", ""), texts(sql));
        assertEquals(List.of(1, 5, 8, 10), positions(sql));
    }

    @Test
    void allOperators() {
        String sql = "= <> < <= > >=";
        assertEquals(List.of(TokenType.EQ, TokenType.NE, TokenType.LT, TokenType.LE, TokenType.GT,
                TokenType.GE, TokenType.EOF), types(sql));
        assertEquals(List.of("=", "<>", "<", "<=", ">", ">=", ""), texts(sql));
    }

    @Test
    void punctuation() {
        assertEquals(List.of(TokenType.LPAREN, TokenType.RPAREN, TokenType.COMMA, TokenType.SEMICOLON,
                TokenType.STAR, TokenType.DOT, TokenType.EOF), types("( ) , ; * ."));
    }

    @Test
    void integers() {
        List<Token> t = Lexer.tokenize("0 42 1000 9223372036854775807");
        assertEquals(5, t.size());
        assertEquals(List.of("0", "42", "1000", "9223372036854775807", ""), texts("0 42 1000 9223372036854775807"));
        assertEquals(TokenType.INTEGER, t.get(3).type());
        assertEquals(new Token(TokenType.INTEGER, "-5", 1), Lexer.tokenize("-5").get(0));
        assertEquals(List.of(TokenType.IDENTIFIER, TokenType.GT, TokenType.INTEGER, TokenType.EOF), types("age>-5"));
        assertEquals("-5", texts("age>-5").get(2));
    }

    @Test
    void integerOutOfRange() {
        SqlSyntaxException e = assertThrows(SqlSyntaxException.class, () -> Lexer.tokenize("99999999999999999999"));
        assertEquals("integer out of range at position 1", e.getMessage());
        e = assertThrows(SqlSyntaxException.class, () -> Lexer.tokenize("SELECT 9223372036854775808"));
        assertEquals("integer out of range at position 8", e.getMessage());
    }

    @Test
    void strings() {
        assertEquals(new Token(TokenType.STRING, "Ada", 1), Lexer.tokenize("'Ada'").get(0));
        assertEquals("it's", texts("'it''s'").get(0));
        assertEquals("", texts("''").get(0));
        assertEquals(TokenType.STRING, types("''").get(0));
        assertEquals("a  b", texts("'a  b'").get(0));
        assertEquals(TokenType.STRING, types("'SELECT'").get(0));
        assertEquals("SELECT", texts("'SELECT'").get(0));
        assertEquals(List.of(TokenType.STRING, TokenType.STRING, TokenType.EOF), types("'x' 'y'"));
        assertEquals(List.of(1, 5, 8), positions("'x' 'y'"));
        assertEquals("a\nb", texts("'a\nb'").get(0));
    }

    @Test
    void booleansAndNulls() {
        assertEquals(List.of(TokenType.BOOLEAN, TokenType.BOOLEAN, TokenType.EOF), types("true FALSE"));
        assertEquals(List.of("TRUE", "FALSE", ""), texts("true FALSE"));
        assertEquals(List.of(TokenType.NULL, TokenType.NULL, TokenType.EOF), types("null NULL"));
        assertEquals(List.of("NULL", "NULL", ""), texts("null NULL"));
    }

    @Test
    void whitespace() {
        List<Token> t = Lexer.tokenize("SELECT\n\tname");
        assertEquals(9, t.get(1).position());
        assertEquals(List.of(TokenType.IDENTIFIER, TokenType.IDENTIFIER, TokenType.EOF), types("a\r\tb"));
    }

    @Test
    void noSpacesNeeded() {
        assertEquals(List.of(TokenType.IDENTIFIER, TokenType.EQ, TokenType.INTEGER, TokenType.EOF), types("a=1"));
        assertEquals(List.of(TokenType.IDENTIFIER, TokenType.LPAREN, TokenType.IDENTIFIER, TokenType.COMMA,
                TokenType.IDENTIFIER, TokenType.RPAREN, TokenType.EOF), types("f(x,y)"));
        assertEquals(TokenType.NE, types("a<>b").get(1));
        assertEquals(TokenType.LE, types("a<=b").get(1));
    }

    @Test
    void unterminatedString() {
        SqlSyntaxException e = assertThrows(SqlSyntaxException.class, () -> Lexer.tokenize("SELECT 'abc"));
        assertEquals("unterminated string at position 8", e.getMessage());
        assertEquals(8, e.position());
        assertEquals("unterminated string", e.problem());
        e = assertThrows(SqlSyntaxException.class, () -> Lexer.tokenize("'"));
        assertEquals(1, e.position());
        e = assertThrows(SqlSyntaxException.class, () -> Lexer.tokenize("'it''s"));
        assertEquals(1, e.position());
    }

    @Test
    void unexpectedCharacters() {
        SqlSyntaxException e = assertThrows(SqlSyntaxException.class, () -> Lexer.tokenize("SELECT #"));
        assertEquals("unexpected character '#' at position 8", e.getMessage());
        e = assertThrows(SqlSyntaxException.class, () -> Lexer.tokenize("a ! b"));
        assertEquals("unexpected character '!' at position 3", e.getMessage());
        e = assertThrows(SqlSyntaxException.class, () -> Lexer.tokenize("a - b"));
        assertEquals("unexpected character '-' at position 3", e.getMessage());
        e = assertThrows(SqlSyntaxException.class, () -> Lexer.tokenize("a -- b"));
        assertEquals("unexpected character '-' at position 3", e.getMessage());
        e = assertThrows(SqlSyntaxException.class, () -> Lexer.tokenize("caf" + "\u00e9"));
        assertEquals("unexpected character '" + "\u00e9" + "' at position 4", e.getMessage());
    }

    @Test
    void fullStatement() {
        assertEquals(List.of(TokenType.KEYWORD, TokenType.IDENTIFIER, TokenType.KEYWORD, TokenType.IDENTIFIER,
                TokenType.KEYWORD, TokenType.IDENTIFIER, TokenType.GT, TokenType.INTEGER, TokenType.SEMICOLON,
                TokenType.EOF), types("SELECT name FROM users WHERE age > 30;"));
    }

    @Test
    void listIsUnmodifiableAndNullRejected() {
        List<Token> t = Lexer.tokenize("a");
        assertThrows(UnsupportedOperationException.class, () -> t.add(new Token(TokenType.EOF, "", 1)));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> Lexer.tokenize(null));
        assertEquals("sql must not be null", e.getMessage());
    }

    @Test
    void tokenRecord() {
        assertEquals(1, new Token(TokenType.EOF, "", 1).position());
        assertEquals("position must be at least 1",
                assertThrows(IllegalArgumentException.class, () -> new Token(TokenType.EOF, "", 0)).getMessage());
        assertEquals("type must not be null",
                assertThrows(IllegalArgumentException.class, () -> new Token(null, "", 1)).getMessage());
        assertEquals("text must not be null",
                assertThrows(IllegalArgumentException.class, () -> new Token(TokenType.EOF, null, 1)).getMessage());
    }

    @Test
    void syntaxException() {
        SqlSyntaxException e = new SqlSyntaxException("bad", 3);
        assertEquals("bad at position 3", e.getMessage());
        assertEquals("bad", e.problem());
        assertEquals(3, e.position());
        assertInstanceOf(RuntimeException.class, e);
    }

    @Test
    void reservedWords() {
        for (String w : List.of("SELECT", "FROM", "WHERE", "NULL", "TRUE")) {
            assertTrue(Lexer.RESERVED_WORDS.contains(w), w);
        }
        for (String w : List.of("ORDER", "HASH", "BTREE", "INTEGER", "TEXT")) {
            assertFalse(Lexer.RESERVED_WORDS.contains(w), w);
        }
        assertThrows(UnsupportedOperationException.class, () -> Lexer.RESERVED_WORDS.add("X"));
        for (String w : Lexer.RESERVED_WORDS) {
            assertNotEquals(TokenType.IDENTIFIER, Lexer.tokenize(w).get(0).type(), w);
            assertNotEquals(TokenType.IDENTIFIER, Lexer.tokenize(w.toLowerCase()).get(0).type(), w);
        }
    }

    @Test
    void typeNamesAreIdentifiers() {
        String sql = "INTEGER bigint Text boolean";
        assertEquals(List.of(TokenType.IDENTIFIER, TokenType.IDENTIFIER, TokenType.IDENTIFIER,
                TokenType.IDENTIFIER, TokenType.EOF), types(sql));
        assertEquals(List.of("INTEGER", "bigint", "Text", "boolean", ""), texts(sql));
    }
}
