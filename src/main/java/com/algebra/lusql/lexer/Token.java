package com.algebra.lusql.lexer;

/**
 * One labelled piece of SQL text with its 1-based position in the text.
 *
 * @param type the kind of the token
 * @param text the text of the token (for strings, the value without quotes)
 * @param position the 1-based position of the first character of the token
 */
public record Token(TokenType type, String text, int position) {

    /**
     * Checks that the parts of the token are valid.
     */
    public Token {
        if (type == null) {
            throw new IllegalArgumentException("type must not be null");
        }
        if (text == null) {
            throw new IllegalArgumentException("text must not be null");
        }
        if (position < 1) {
            throw new IllegalArgumentException("position must be at least 1");
        }
    }
}
