package com.algebra.lusql.parser;

import com.algebra.lusql.lexer.Lexer;
import com.algebra.lusql.lexer.SqlSyntaxException;
import com.algebra.lusql.lexer.Token;
import com.algebra.lusql.lexer.TokenType;

import java.util.List;

/**
 * A recursive descent parser for the tokens of LUSQL.
 * This version knows only the expression rules. The order of operations is:
 * comparisons and IS NULL bind tightest, then AND, then OR.
 */
public final class Parser {

    private static final int MAX_DEPTH = 100;

    private final List<Token> tokens;
    private int index;
    private int depth;

    /**
     * Creates a parser over a list of tokens that ends with an EOF token.
     *
     * @param tokens the tokens, must end with EOF
     */
    public Parser(List<Token> tokens) {
        if (tokens == null) {
            throw new IllegalArgumentException("tokens must not be null");
        }
        if (tokens.isEmpty() || tokens.get(tokens.size() - 1).type() != TokenType.EOF) {
            throw new IllegalArgumentException("tokens must end with EOF");
        }
        this.tokens = List.copyOf(tokens);
        this.index = 0;
        this.depth = 0;
    }

    /**
     * Parses a complete expression from text. The whole text must be used.
     *
     * @param sql the text of the expression
     * @return the expression tree
     */
    public static Expr expression(String sql) {
        Parser parser = new Parser(Lexer.tokenize(sql));
        Expr result = parser.parseExpression();
        Token t = parser.current();
        if (t.type() != TokenType.EOF) {
            throw parser.unexpected(t);
        }
        return result;
    }

    /**
     * Parses one expression starting at the current token. The rest of the
     * tokens is left unread.
     *
     * @return the expression tree
     */
    public Expr parseExpression() {
        return parseOr();
    }

    private Token current() {
        return tokens.get(index);
    }

    private void advance() {
        if (current().type() != TokenType.EOF) {
            index++;
        }
    }

    private boolean isKeyword(String text) {
        Token t = current();
        return t.type() == TokenType.KEYWORD && t.text().equals(text);
    }

    private SqlSyntaxException unexpected(Token token) {
        if (token.type() == TokenType.EOF) {
            return new SqlSyntaxException("unexpected end of input", token.position());
        }
        return new SqlSyntaxException("unexpected '" + token.text() + "'", token.position());
    }

    private Expr parseOr() {
        Expr left = parseAnd();
        while (isKeyword("OR")) {
            advance();
            Expr right = parseAnd();
            left = new Expr.BinaryExpr(Expr.BinaryOp.OR, left, right);
        }
        return left;
    }

    private Expr parseAnd() {
        Expr left = parseComparison();
        while (isKeyword("AND")) {
            advance();
            Expr right = parseComparison();
            left = new Expr.BinaryExpr(Expr.BinaryOp.AND, left, right);
        }
        return left;
    }

    private Expr parseComparison() {
        Expr left = parsePrimary();
        while (true) {
            Token t = current();
            Expr.BinaryOp op = switch (t.type()) {
                case EQ -> Expr.BinaryOp.EQ;
                case NE -> Expr.BinaryOp.NE;
                case LT -> Expr.BinaryOp.LT;
                case LE -> Expr.BinaryOp.LE;
                case GT -> Expr.BinaryOp.GT;
                case GE -> Expr.BinaryOp.GE;
                default -> null;
            };
            if (op != null) {
                advance();
                Expr right = parsePrimary();
                left = new Expr.BinaryExpr(op, left, right);
            } else if (isKeyword("IS")) {
                advance();
                boolean negated = false;
                if (isKeyword("NOT")) {
                    advance();
                    negated = true;
                }
                if (current().type() != TokenType.NULL) {
                    throw new SqlSyntaxException("expected NULL", current().position());
                }
                advance();
                left = new Expr.IsNull(left, negated);
            } else {
                break;
            }
        }
        return left;
    }

    private Expr parsePrimary() {
        Token t = current();
        switch (t.type()) {
            case INTEGER:
                advance();
                return new Expr.Literal(Long.parseLong(t.text()));
            case STRING:
                advance();
                return new Expr.Literal(t.text());
            case BOOLEAN:
                advance();
                return new Expr.Literal(Boolean.valueOf(t.text().equals("TRUE")));
            case NULL:
                advance();
                return new Expr.Literal(null);
            case IDENTIFIER: {
                advance();
                if (current().type() == TokenType.DOT) {
                    advance();
                    Token second = current();
                    if (second.type() != TokenType.IDENTIFIER) {
                        throw new SqlSyntaxException("expected a column name after '.'", second.position());
                    }
                    advance();
                    return new Expr.ColumnRef(t.text(), second.text());
                }
                return new Expr.ColumnRef(null, t.text());
            }
            case LPAREN: {
                advance();
                depth = depth + 1;
                if (depth > MAX_DEPTH) {
                    throw new SqlSyntaxException("expression nested too deeply", t.position());
                }
                Expr inner = parseOr();
                if (current().type() != TokenType.RPAREN) {
                    throw new SqlSyntaxException("expected ')'", current().position());
                }
                advance();
                depth = depth - 1;
                return inner;
            }
            default:
                throw unexpected(t);
        }
    }
}
