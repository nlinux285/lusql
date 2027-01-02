package com.algebra.lusql.parser;

import java.util.ArrayList;
import java.util.List;

import com.algebra.lusql.catalog.Column;

/**
 * A parsed SQL statement. The set of statement kinds is closed, so a switch
 * over them needs no default branch.
 */
public sealed interface Statement permits Statement.CreateTable, Statement.DropTable,
        Statement.AlterAddColumn, Statement.Insert, Statement.Update, Statement.Delete,
        Statement.Select {

    /** CREATE TABLE with a name and its columns. */
    record CreateTable(String name, List<Column> columns) implements Statement {
        public CreateTable {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("table name must not be blank");
            }
            if (columns == null || columns.isEmpty()) {
                throw new IllegalArgumentException("a table needs at least one column");
            }
            columns = List.copyOf(columns);
        }
    }

    /** DROP TABLE, optionally with IF EXISTS. */
    record DropTable(String name, boolean ifExists) implements Statement {
        public DropTable {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("table name must not be blank");
            }
        }
    }

    /** ALTER TABLE ... ADD COLUMN. */
    record AlterAddColumn(String table, Column column) implements Statement {
        public AlterAddColumn {
            if (table == null || table.isBlank()) {
                throw new IllegalArgumentException("table name must not be blank");
            }
            if (column == null) {
                throw new IllegalArgumentException("column must not be null");
            }
        }
    }

    /** INSERT INTO with an optional column list and one or more VALUES rows. */
    record Insert(String table, List<String> columns, List<List<Expr>> rows) implements Statement {
        public Insert {
            if (table == null || table.isBlank()) {
                throw new IllegalArgumentException("table name must not be blank");
            }
            if (columns == null) {
                throw new IllegalArgumentException("columns must not be null");
            }
            if (rows == null || rows.isEmpty()) {
                throw new IllegalArgumentException("an INSERT needs at least one row");
            }
            for (List<Expr> row : rows) {
                if (row == null || row.isEmpty()) {
                    throw new IllegalArgumentException("a row needs at least one value");
                }
            }
            columns = List.copyOf(columns);
            List<List<Expr>> copy = new ArrayList<>();
            for (List<Expr> row : rows) {
                copy.add(List.copyOf(row));
            }
            rows = List.copyOf(copy);
        }
    }

    /** One SET item of an UPDATE: a column and its new value. */
    record Assignment(String column, Expr value) {
        public Assignment {
            if (column == null || column.isBlank()) {
                throw new IllegalArgumentException("column name must not be blank");
            }
            if (value == null) {
                throw new IllegalArgumentException("value must not be null");
            }
        }
    }

    /** UPDATE with assignments and an optional WHERE (null when absent). */
    record Update(String table, List<Assignment> assignments, Expr where) implements Statement {
        public Update {
            if (table == null || table.isBlank()) {
                throw new IllegalArgumentException("table name must not be blank");
            }
            if (assignments == null || assignments.isEmpty()) {
                throw new IllegalArgumentException("an UPDATE needs at least one assignment");
            }
            assignments = List.copyOf(assignments);
        }
    }

    /** DELETE FROM with an optional WHERE (null when absent). */
    record Delete(String table, Expr where) implements Statement {
        public Delete {
            if (table == null || table.isBlank()) {
                throw new IllegalArgumentException("table name must not be blank");
            }
        }
    }

    /** A table in a FROM or JOIN with an optional alias (null when absent). */
    record TableRef(String name, String alias) {
        public TableRef {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("table name must not be blank");
            }
            if (alias != null && alias.isBlank()) {
                throw new IllegalArgumentException("alias must not be blank");
            }
        }
    }

    /** One inner join of a table on a condition. */
    record Join(TableRef table, Expr on) {
        public Join {
            if (table == null) {
                throw new IllegalArgumentException("table must not be null");
            }
            if (on == null) {
                throw new IllegalArgumentException("on must not be null");
            }
        }
    }

    /** SELECT with star or a column list, a FROM table, joins and an optional WHERE. */
    record Select(boolean star, List<Expr.ColumnRef> columns, TableRef from, List<Join> joins,
            Expr where) implements Statement {
        public Select {
            if (columns == null) {
                throw new IllegalArgumentException("columns must not be null");
            }
            if (from == null) {
                throw new IllegalArgumentException("from must not be null");
            }
            if (joins == null) {
                throw new IllegalArgumentException("joins must not be null");
            }
            if (star && !columns.isEmpty()) {
                throw new IllegalArgumentException("SELECT * takes no column list");
            }
            if (!star && columns.isEmpty()) {
                throw new IllegalArgumentException("a SELECT needs * or at least one column");
            }
            columns = List.copyOf(columns);
            joins = List.copyOf(joins);
        }
    }
}
