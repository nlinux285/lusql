package com.algebra.lusql.lexer;

/**
 * Unchecked exception for a syntax problem in an SQL text.
 * The message has the form "PROBLEM at position POSITION".
 * The lexer throws it for bad spelling, and the parser reuses it for its own errors.
 */
public class SqlSyntaxException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String problem;
    private final int position;

    /**
     * Creates the exception.
     *
     * @param problem  short description of the problem
     * @param position 1-based position in the SQL text where the problem was found
     */
    public SqlSyntaxException(String problem, int position) {
        super(problem + " at position " + position);
        this.problem = problem;
        this.position = position;
    }

    /**
     * Returns the short description of the problem.
     *
     * @return the problem text without the position
     */
    public String problem() {
        return problem;
    }

    /**
     * Returns the 1-based position of the problem.
     *
     * @return the position in the SQL text
     */
    public int position() {
        return position;
    }
}
