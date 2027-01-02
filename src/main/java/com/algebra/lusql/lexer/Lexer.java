package com.algebra.lusql.lexer;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Cuts an SQL text into tokens. It checks only how words are spelled, not grammar.
 *
 * <p>Reserved words: SELECT, FROM, WHERE, INSERT, INTO, VALUES, UPDATE, SET, DELETE, CREATE,
 * TABLE, DROP, ALTER, ADD, COLUMN, IF, EXISTS, AND, OR, NOT, IS, JOIN, INNER, ON, INDEX, USING,
 * AS, TRUE, FALSE, NULL.
 *
 * <p>Words outside this list, for example ORDER, HASH, BTREE and the type names INTEGER, BIGINT,
 * TEXT, BOOLEAN, are ordinary identifiers.
 */
public final class Lexer {

    /** The reserved words of the language, in upper case. */
    public static final Set<String> RESERVED_WORDS = Set.of(
            "SELECT", "FROM", "WHERE", "INSERT", "INTO", "VALUES", "UPDATE", "SET", "DELETE",
            "CREATE", "TABLE", "DROP", "ALTER", "ADD", "COLUMN", "IF", "EXISTS", "AND", "OR",
            "NOT", "IS", "JOIN", "INNER", "ON", "INDEX", "USING", "AS", "TRUE", "FALSE", "NULL");

    private Lexer() {
    }

    /**
     * Splits the given SQL text into tokens. The result always ends with one EOF token.
     *
     * @param sql the SQL text
     * @return an unmodifiable list of tokens
     */
    public static List<Token> tokenize(String sql) {
        if (sql == null) {
            throw new IllegalArgumentException("sql must not be null");
        }
        List<Token> tokens = new ArrayList<>();
        int n = sql.length();
        int i = 0;
        while (i < n) {
            char c = sql.charAt(i);
            int pos = i + 1;
            if (c == ' ' || c == '\t' || c == '\r' || c == '\n') {
                i++;
            } else if (isLetter(c) || c == '_') {
                int start = i;
                while (i < n && (isLetter(sql.charAt(i)) || isDigit(sql.charAt(i)) || sql.charAt(i) == '_')) {
                    i++;
                }
                String word = sql.substring(start, i);
                String upper = word.toUpperCase();
                if (upper.equals("TRUE") || upper.equals("FALSE")) {
                    tokens.add(new Token(TokenType.BOOLEAN, upper, pos));
                } else if (upper.equals("NULL")) {
                    tokens.add(new Token(TokenType.NULL, upper, pos));
                } else if (RESERVED_WORDS.contains(upper)) {
                    tokens.add(new Token(TokenType.KEYWORD, upper, pos));
                } else {
                    tokens.add(new Token(TokenType.IDENTIFIER, word, pos));
                }
            } else if (isDigit(c) || (c == '-' && i + 1 < n && isDigit(sql.charAt(i + 1)))) {
                int start = i;
                i++;
                while (i < n && isDigit(sql.charAt(i))) {
                    i++;
                }
                String text = sql.substring(start, i);
                try {
                    Long.parseLong(text);
                } catch (NumberFormatException e) {
                    throw new SqlSyntaxException("integer out of range", pos);
                }
                tokens.add(new Token(TokenType.INTEGER, text, pos));
            } else if (c == '\'') {
                StringBuilder value = new StringBuilder();
                i++;
                boolean closed = false;
                while (i < n) {
                    char d = sql.charAt(i);
                    if (d == '\'') {
                        if (i + 1 < n && sql.charAt(i + 1) == '\'') {
                            value.append('\'');
                            i += 2;
                        } else {
                            i++;
                            closed = true;
                            break;
                        }
                    } else {
                        value.append(d);
                        i++;
                    }
                }
                if (!closed) {
                    throw new SqlSyntaxException("unterminated string", pos);
                }
                tokens.add(new Token(TokenType.STRING, value.toString(), pos));
            } else if (c == '=') {
                tokens.add(new Token(TokenType.EQ, "=", pos));
                i++;
            } else if (c == '<') {
                if (i + 1 < n && sql.charAt(i + 1) == '=') {
                    tokens.add(new Token(TokenType.LE, "<=", pos));
                    i += 2;
                } else if (i + 1 < n && sql.charAt(i + 1) == '>') {
                    tokens.add(new Token(TokenType.NE, "<>", pos));
                    i += 2;
                } else {
                    tokens.add(new Token(TokenType.LT, "<", pos));
                    i++;
                }
            } else if (c == '>') {
                if (i + 1 < n && sql.charAt(i + 1) == '=') {
                    tokens.add(new Token(TokenType.GE, ">=", pos));
                    i += 2;
                } else {
                    tokens.add(new Token(TokenType.GT, ">", pos));
                    i++;
                }
            } else if (c == '(') {
                tokens.add(new Token(TokenType.LPAREN, "(", pos));
                i++;
            } else if (c == ')') {
                tokens.add(new Token(TokenType.RPAREN, ")", pos));
                i++;
            } else if (c == ',') {
                tokens.add(new Token(TokenType.COMMA, ",", pos));
                i++;
            } else if (c == ';') {
                tokens.add(new Token(TokenType.SEMICOLON, ";", pos));
                i++;
            } else if (c == '*') {
                tokens.add(new Token(TokenType.STAR, "*", pos));
                i++;
            } else if (c == '.') {
                tokens.add(new Token(TokenType.DOT, ".", pos));
                i++;
            } else {
                throw new SqlSyntaxException("unexpected character '" + c + "'", pos);
            }
        }
        tokens.add(new Token(TokenType.EOF, "", n + 1));
        return List.copyOf(tokens);
    }

    private static boolean isLetter(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }
}
