package com.algebra.lusql.parser;

import com.algebra.lusql.lexer.Lexer;
import com.algebra.lusql.lexer.SqlSyntaxException;
import com.algebra.lusql.lexer.Token;
import com.algebra.lusql.lexer.TokenType;

import com.algebra.lusql.catalog.Column;
import com.algebra.lusql.catalog.Type;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A recursive descent parser for the tokens of LUSQL.
 * This version knows the expression rules and the statement rules for DDL and DML (CREATE, DROP, ALTER, INSERT, UPDATE, DELETE and a single-table SELECT). The order of operations is:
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

    /** Parses one statement starting at the current token; does not consume a semicolon. */
    public Statement parseStatement() {
        Token t = current();
        if (t.type() == TokenType.KEYWORD) {
            switch (t.text()) {
                case "CREATE":
                    return parseCreateTable();
                case "DROP":
                    return parseDropTable();
                case "INSERT":
                    return parseInsert();
                case "UPDATE":
                    return parseUpdate();
                case "DELETE":
                    return parseDelete();
                case "SELECT":
                    return parseSelect();
                case "ALTER":
                    return parseAlterTable();
                default:
                    break;
            }
        }
        if (t.type() == TokenType.EOF) {
            throw unexpected(t);
        }
        throw new SqlSyntaxException("unknown statement '" + t.text() + "'", t.position());
    }

    /** Parses one statement from text, allowing one optional trailing semicolon. */
    public static Statement statement(String sql) {
        Parser parser = new Parser(Lexer.tokenize(sql));
        Statement result = parser.parseStatement();
        if (parser.current().type() == TokenType.SEMICOLON) {
            parser.advance();
        }
        if (parser.current().type() != TokenType.EOF) {
            throw parser.unexpected(parser.current());
        }
        return result;
    }

    private Statement parseCreateTable() {
        advance();
        expectKeyword("TABLE");
        String name = expectIdentifier();
        if (current().type() != TokenType.LPAREN) {
            throw failure("'('");
        }
        advance();
        List<Column> columns = new ArrayList<>();
        while (true) {
            columns.add(parseColumnDef());
            if (current().type() == TokenType.COMMA) {
                advance();
            } else if (current().type() == TokenType.RPAREN) {
                advance();
                break;
            } else {
                throw failure("',' or ')'");
            }
        }
        return new Statement.CreateTable(name, columns);
    }

    private Statement parseDropTable() {
        advance();
        expectKeyword("TABLE");
        boolean ifExists = false;
        if (isKeyword("IF")) {
            advance();
            expectKeyword("EXISTS");
            ifExists = true;
        }
        String name = expectIdentifier();
        return new Statement.DropTable(name, ifExists);
    }

    private Statement parseAlterTable() {
        advance();
        expectKeyword("TABLE");
        String table = expectIdentifier();
        expectKeyword("ADD");
        expectKeyword("COLUMN");
        Column column = parseColumnDef();
        return new Statement.AlterAddColumn(table, column);
    }

    private Column parseColumnDef() {
        String name = expectIdentifier();
        Token typeToken = current();
        if (typeToken.type() != TokenType.IDENTIFIER) {
            throw unexpected(typeToken);
        }
        Type type;
        try {
            type = Type.valueOf(typeToken.text().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new SqlSyntaxException("unknown type '" + typeToken.text() + "'", typeToken.position());
        }
        advance();
        boolean nullable = true;
        if (isKeyword("NOT")) {
            advance();
            if (current().type() != TokenType.NULL) {
                throw failure("NULL");
            }
            advance();
            nullable = false;
        }
        return new Column(name, type, nullable);
    }

    private void expectKeyword(String word) {
        if (isKeyword(word)) {
            advance();
            return;
        }
        throw failure(word);
    }

    private String expectIdentifier() {
        Token t = current();
        if (t.type() != TokenType.IDENTIFIER) {
            throw unexpected(t);
        }
        advance();
        return t.text();
    }

    private SqlSyntaxException failure(String expected) {
        if (current().type() == TokenType.EOF) {
            return unexpected(current());
        }
        return new SqlSyntaxException("expected " + expected, current().position());
    }

    private Statement parseInsert() {
        advance();
        expectKeyword("INTO");
        String table = expectIdentifier();
        List<String> columns = new ArrayList<>();
        if (current().type() == TokenType.LPAREN) {
            advance();
            while (true) {
                columns.add(expectIdentifier());
                if (current().type() == TokenType.COMMA) {
                    advance();
                } else if (current().type() == TokenType.RPAREN) {
                    advance();
                    break;
                } else {
                    throw failure("',' or ')'");
                }
            }
        }
        expectKeyword("VALUES");
        List<List<Expr>> rows = new ArrayList<>();
        while (true) {
            if (current().type() != TokenType.LPAREN) {
                throw failure("'('");
            }
            advance();
            List<Expr> row = new ArrayList<>();
            while (true) {
                row.add(parseExpression());
                if (current().type() == TokenType.COMMA) {
                    advance();
                } else if (current().type() == TokenType.RPAREN) {
                    advance();
                    break;
                } else {
                    throw failure("',' or ')'");
                }
            }
            rows.add(row);
            if (current().type() == TokenType.COMMA) {
                advance();
            } else {
                break;
            }
        }
        return new Statement.Insert(table, columns, rows);
    }

    private Statement parseUpdate() {
        advance();
        String table = expectIdentifier();
        expectKeyword("SET");
        List<Statement.Assignment> assignments = new ArrayList<>();
        while (true) {
            String column = expectIdentifier();
            if (current().type() != TokenType.EQ) {
                throw failure("'='");
            }
            advance();
            Expr value = parseExpression();
            assignments.add(new Statement.Assignment(column, value));
            if (current().type() == TokenType.COMMA) {
                advance();
            } else {
                break;
            }
        }
        Expr where = parseOptionalWhere();
        return new Statement.Update(table, assignments, where);
    }

    private Statement parseDelete() {
        advance();
        expectKeyword("FROM");
        String table = expectIdentifier();
        Expr where = parseOptionalWhere();
        return new Statement.Delete(table, where);
    }

    private Statement parseSelect() {
        advance();
        boolean star = false;
        List<Expr.ColumnRef> columns = new ArrayList<>();
        if (current().type() == TokenType.STAR) {
            advance();
            star = true;
        } else {
            while (true) {
                columns.add(parseColumnRef());
                if (current().type() == TokenType.COMMA) {
                    advance();
                } else {
                    break;
                }
            }
        }
        expectKeyword("FROM");
        String table = expectIdentifier();
        Expr where = parseOptionalWhere();
        return new Statement.Select(star, columns, new Statement.TableRef(table, null), List.of(), where);
    }

    private Expr.ColumnRef parseColumnRef() {
        String name = expectIdentifier();
        if (current().type() == TokenType.DOT) {
            advance();
            Token second = current();
            if (second.type() != TokenType.IDENTIFIER) {
                throw new SqlSyntaxException("expected a column name after '.'", second.position());
            }
            advance();
            return new Expr.ColumnRef(name, second.text());
        }
        return new Expr.ColumnRef(null, name);
    }

    private Expr parseOptionalWhere() {
        if (isKeyword("WHERE")) {
            advance();
            return parseExpression();
        }
        return null;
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
