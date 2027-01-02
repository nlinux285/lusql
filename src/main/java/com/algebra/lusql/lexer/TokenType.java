package com.algebra.lusql.lexer;

/**
 * The kinds of tokens produced by the {@link Lexer}.
 */
public enum TokenType {
    /** A reserved SQL word such as SELECT. */
    KEYWORD,
    /** A name written by the user, case kept. */
    IDENTIFIER,
    /** A whole number, optionally negative. */
    INTEGER,
    /** A quoted text value. */
    STRING,
    /** The word TRUE or FALSE. */
    BOOLEAN,
    /** The word NULL. */
    NULL,
    /** The equals sign. */
    EQ,
    /** The not-equal operator. */
    NE,
    /** The less-than operator. */
    LT,
    /** The less-or-equal operator. */
    LE,
    /** The greater-than operator. */
    GT,
    /** The greater-or-equal operator. */
    GE,
    /** The left parenthesis. */
    LPAREN,
    /** The right parenthesis. */
    RPAREN,
    /** The comma. */
    COMMA,
    /** The semicolon. */
    SEMICOLON,
    /** The star sign. */
    STAR,
    /** The period. */
    DOT,
    /** The end of the text. */
    EOF
}
