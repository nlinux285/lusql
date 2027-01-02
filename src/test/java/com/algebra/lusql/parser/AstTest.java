package com.algebra.lusql.parser;

import static org.junit.jupiter.api.Assertions.*;

import com.algebra.lusql.catalog.Column;
import com.algebra.lusql.catalog.Type;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Tests for the syntax tree records. */
class AstTest {

    private static String msg(Runnable r) {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, r::run);
        return e.getMessage();
    }

    private static Expr.ColumnRef col(String n) {
        return new Expr.ColumnRef(null, n);
    }

    private static Statement.TableRef users() {
        return new Statement.TableRef("users", null);
    }

    private static Expr eqExpr() {
        return new Expr.BinaryExpr(Expr.BinaryOp.EQ, col("id"), new Expr.Literal(1L));
    }

    private static Expr tree() {
        return new Expr.BinaryExpr(Expr.BinaryOp.AND,
                new Expr.BinaryExpr(Expr.BinaryOp.GT, new Expr.ColumnRef(null, "age"), new Expr.Literal(30L)),
                new Expr.BinaryExpr(Expr.BinaryOp.EQ, new Expr.ColumnRef(null, "name"), new Expr.Literal("Ada")));
    }

    @Test
    void columnRef() {
        Expr.ColumnRef a = new Expr.ColumnRef(null, "age");
        assertNull(a.table());
        assertEquals("age", a.column());
        Expr.ColumnRef b = new Expr.ColumnRef("u", "name");
        assertEquals("u", b.table());
        assertEquals("name", b.column());
        assertEquals("column name must not be blank", msg(() -> new Expr.ColumnRef(null, null)));
        assertEquals("column name must not be blank", msg(() -> new Expr.ColumnRef(null, "")));
        assertEquals("column name must not be blank", msg(() -> new Expr.ColumnRef(null, " ")));
        assertEquals("table qualifier must not be blank", msg(() -> new Expr.ColumnRef("", "x")));
        assertEquals(new Expr.ColumnRef("u", "n"), new Expr.ColumnRef("u", "n"));
        assertNotEquals(new Expr.ColumnRef("u", "n"), new Expr.ColumnRef("v", "n"));
    }

    @Test
    void literal() {
        assertNull(new Expr.Literal(null).value());
        assertEquals(30L, new Expr.Literal(30L).value());
        assertEquals("Ada", new Expr.Literal("Ada").value());
        assertEquals(true, new Expr.Literal(true).value());
        String m = "a literal must be null, a Long, a String or a Boolean";
        assertEquals(m, msg(() -> new Expr.Literal(1)));
        assertEquals(m, msg(() -> new Expr.Literal(1.5)));
    }

    @Test
    void binaryExpr() {
        Expr l = col("a");
        Expr r = new Expr.Literal(1L);
        Expr.BinaryExpr b = new Expr.BinaryExpr(Expr.BinaryOp.LT, l, r);
        assertEquals(Expr.BinaryOp.LT, b.op());
        assertSame(l, b.left());
        assertSame(r, b.right());
        assertEquals("op must not be null", msg(() -> new Expr.BinaryExpr(null, l, r)));
        assertEquals("left must not be null", msg(() -> new Expr.BinaryExpr(Expr.BinaryOp.EQ, null, r)));
        assertEquals("right must not be null", msg(() -> new Expr.BinaryExpr(Expr.BinaryOp.EQ, l, null)));
    }

    @Test
    void handBuiltTree() {
        Expr.BinaryExpr t = (Expr.BinaryExpr) tree();
        assertEquals(Expr.BinaryOp.AND, t.op());
        assertEquals(Expr.BinaryOp.GT, ((Expr.BinaryExpr) t.left()).op());
        assertEquals(Expr.BinaryOp.EQ, ((Expr.BinaryExpr) t.right()).op());
        assertEquals(tree(), tree());
    }

    @Test
    void isNull() {
        Expr c = col("a");
        assertSame(c, new Expr.IsNull(c, true).operand());
        assertTrue(new Expr.IsNull(c, true).negated());
        assertFalse(new Expr.IsNull(c, false).negated());
        assertEquals("operand must not be null", msg(() -> new Expr.IsNull(null, false)));
    }

    @Test
    void binaryOpOrder() {
        assertArrayEquals(new Expr.BinaryOp[] {Expr.BinaryOp.EQ, Expr.BinaryOp.NE, Expr.BinaryOp.LT,
                Expr.BinaryOp.LE, Expr.BinaryOp.GT, Expr.BinaryOp.GE, Expr.BinaryOp.AND, Expr.BinaryOp.OR},
                Expr.BinaryOp.values());
    }

    private static String kind(Expr e) {
        return switch (e) {
            case Expr.ColumnRef c -> "column";
            case Expr.Literal l -> "literal";
            case Expr.BinaryExpr b -> "binary";
            case Expr.IsNull n -> "isnull";
        };
    }

    private static String kind(Statement s) {
        return switch (s) {
            case Statement.CreateTable c -> "create";
            case Statement.DropTable d -> "drop";
            case Statement.AlterAddColumn a -> "alter";
            case Statement.Insert i -> "insert";
            case Statement.Update u -> "update";
            case Statement.Delete d -> "delete";
            case Statement.Select q -> "select";
        };
    }

    private static Statement.CreateTable create() {
        return new Statement.CreateTable("users", List.of(new Column("id", Type.INTEGER, false),
                new Column("name", Type.TEXT, true)));
    }

    private static Statement.Select selectStar() {
        return new Statement.Select(true, List.of(), users(), List.of(), null);
    }

    @Test
    void exhaustiveSwitches() {
        assertEquals("column", kind((Expr) col("a")));
        assertEquals("literal", kind((Expr) new Expr.Literal(1L)));
        assertEquals("binary", kind(eqExpr()));
        assertEquals("isnull", kind((Expr) new Expr.IsNull(col("a"), false)));
        assertEquals("create", kind((Statement) create()));
        assertEquals("drop", kind((Statement) new Statement.DropTable("t", false)));
        assertEquals("alter", kind((Statement) new Statement.AlterAddColumn("t", new Column("c", Type.BIGINT, true))));
        assertEquals("insert", kind((Statement) new Statement.Insert("t", List.of(),
                List.of(List.of(new Expr.Literal(1L))))));
        assertEquals("update", kind((Statement) new Statement.Update("t",
                List.of(new Statement.Assignment("a", new Expr.Literal(1L))), null)));
        assertEquals("delete", kind((Statement) new Statement.Delete("t", null)));
        assertEquals("select", kind((Statement) selectStar()));
    }

    @Test
    void createTable() {
        Statement.CreateTable c = create();
        assertEquals("users", c.name());
        assertEquals(2, c.columns().size());
        assertEquals("id", c.columns().get(0).name());
        assertEquals("name", c.columns().get(1).name());

        List<Column> src = new ArrayList<>();
        src.add(new Column("id", Type.INTEGER, false));
        src.add(new Column("name", Type.TEXT, true));
        Statement.CreateTable copy = new Statement.CreateTable("users", src);
        src.add(new Column("x", Type.BOOLEAN, true));
        assertEquals(2, copy.columns().size());
        assertThrows(UnsupportedOperationException.class,
                () -> copy.columns().add(new Column("y", Type.TEXT, true)));

        List<Column> ok = c.columns();
        assertEquals("table name must not be blank", msg(() -> new Statement.CreateTable(" ", ok)));
        assertEquals("a table needs at least one column", msg(() -> new Statement.CreateTable("t", null)));
        assertEquals("a table needs at least one column", msg(() -> new Statement.CreateTable("t", List.of())));
    }

    @Test
    void dropTable() {
        assertTrue(new Statement.DropTable("t", true).ifExists());
        assertFalse(new Statement.DropTable("t", false).ifExists());
        assertEquals("t", new Statement.DropTable("t", false).name());
        assertEquals("table name must not be blank", msg(() -> new Statement.DropTable("", false)));
        assertEquals("table name must not be blank", msg(() -> new Statement.DropTable(null, false)));
    }

    @Test
    void alterAddColumn() {
        Column c = new Column("age", Type.INTEGER, true);
        Statement.AlterAddColumn a = new Statement.AlterAddColumn("users", c);
        assertEquals("users", a.table());
        assertEquals(c, a.column());
        assertEquals("table name must not be blank", msg(() -> new Statement.AlterAddColumn(" ", c)));
        assertEquals("column must not be null", msg(() -> new Statement.AlterAddColumn("users", null)));
    }

    @Test
    void insert() {
        List<Expr> r1 = new ArrayList<>(List.of(new Expr.Literal(1L), new Expr.Literal("Ada")));
        List<Expr> r2 = new ArrayList<>(List.of(new Expr.Literal(2L), new Expr.Literal("Bob")));
        List<List<Expr>> rows = new ArrayList<>(List.of(r1, r2));
        Statement.Insert i = new Statement.Insert("users", List.of(), rows);
        assertEquals("users", i.table());
        assertTrue(i.columns().isEmpty());
        assertEquals(2, i.rows().size());
        assertEquals(2, i.rows().get(0).size());
        assertEquals(2, i.rows().get(1).size());
        r1.add(new Expr.Literal(9L));
        rows.add(r2);
        assertEquals(2, i.rows().size());
        assertEquals(2, i.rows().get(0).size());

        Statement.Insert named = new Statement.Insert("users", List.of("id", "name"), i.rows());
        assertEquals(List.of("id", "name"), named.columns());

        List<List<Expr>> ok = i.rows();
        assertEquals("columns must not be null", msg(() -> new Statement.Insert("users", null, ok)));
        assertEquals("an INSERT needs at least one row", msg(() -> new Statement.Insert("users", List.of(), null)));
        assertEquals("an INSERT needs at least one row", msg(() -> new Statement.Insert("users", List.of(), List.of())));
        List<List<Expr>> emptyRow = List.of(List.of());
        assertEquals("a row needs at least one value", msg(() -> new Statement.Insert("users", List.of(), emptyRow)));
        assertEquals("table name must not be blank", msg(() -> new Statement.Insert("", List.of(), ok)));
    }

    @Test
    void update() {
        Statement.Assignment as = new Statement.Assignment("age", new Expr.Literal(31L));
        Expr where = eqExpr();
        Statement.Update u = new Statement.Update("users", List.of(as), where);
        assertEquals("users", u.table());
        assertEquals(List.of(as), u.assignments());
        assertSame(where, u.where());
        assertNull(new Statement.Update("users", List.of(as), null).where());
        assertEquals("an UPDATE needs at least one assignment", msg(() -> new Statement.Update("users", List.of(), null)));
        assertEquals("an UPDATE needs at least one assignment", msg(() -> new Statement.Update("users", null, null)));
        assertEquals("table name must not be blank", msg(() -> new Statement.Update(" ", List.of(as), null)));
        assertEquals("column name must not be blank", msg(() -> new Statement.Assignment("", new Expr.Literal(1L))));
        assertEquals("value must not be null", msg(() -> new Statement.Assignment("a", null)));
        assertEquals("age", as.column());
    }

    @Test
    void delete() {
        Expr where = eqExpr();
        Statement.Delete d = new Statement.Delete("users", where);
        assertEquals("users", d.table());
        assertSame(where, d.where());
        assertNull(new Statement.Delete("users", null).where());
        assertEquals("table name must not be blank", msg(() -> new Statement.Delete("", null)));
    }

    @Test
    void tableRef() {
        assertNull(new Statement.TableRef("users", null).alias());
        Statement.TableRef t = new Statement.TableRef("users", "u");
        assertEquals("users", t.name());
        assertEquals("u", t.alias());
        assertEquals("alias must not be blank", msg(() -> new Statement.TableRef("users", "")));
        assertEquals("table name must not be blank", msg(() -> new Statement.TableRef(" ", null)));
    }

    @Test
    void join() {
        Statement.TableRef t = new Statement.TableRef("cities", "c");
        Expr on = eqExpr();
        Statement.Join j = new Statement.Join(t, on);
        assertSame(t, j.table());
        assertSame(on, j.on());
        assertEquals("table must not be null", msg(() -> new Statement.Join(null, on)));
        assertEquals("on must not be null", msg(() -> new Statement.Join(t, null)));
    }

    @Test
    void select() {
        Statement.Select s = selectStar();
        assertTrue(s.star());
        assertTrue(s.columns().isEmpty());
        assertTrue(s.joins().isEmpty());
        assertNull(s.where());
        assertEquals("users", s.from().name());

        Expr where = new Expr.BinaryExpr(Expr.BinaryOp.GT, col("age"), new Expr.Literal(30L));
        Statement.Select s2 = new Statement.Select(false, List.of(col("name")), users(), List.of(), where);
        assertFalse(s2.star());
        assertEquals(List.of(col("name")), s2.columns());
        assertSame(where, s2.where());

        List<Expr.ColumnRef> one = List.of(col("a"));
        List<Statement.Join> noJoins = List.of();
        assertEquals("SELECT * takes no column list", msg(() -> new Statement.Select(true, one, users(), noJoins, null)));
        assertEquals("a SELECT needs * or at least one column", msg(() -> new Statement.Select(false, List.of(), users(), noJoins, null)));
        assertEquals("columns must not be null", msg(() -> new Statement.Select(true, null, users(), noJoins, null)));
        assertEquals("from must not be null", msg(() -> new Statement.Select(true, List.of(), null, noJoins, null)));
        assertEquals("joins must not be null", msg(() -> new Statement.Select(true, List.of(), users(), null, null)));

        Expr on = new Expr.BinaryExpr(Expr.BinaryOp.EQ, new Expr.ColumnRef("u", "city_id"), new Expr.ColumnRef("c", "id"));
        Statement.Join j = new Statement.Join(new Statement.TableRef("cities", "c"), on);
        Statement.Select sj = new Statement.Select(true, List.of(), new Statement.TableRef("users", "u"), List.of(j), null);
        assertEquals(1, sj.joins().size());
        assertThrows(UnsupportedOperationException.class, () -> sj.joins().add(j));

        assertEquals(selectStar(), selectStar());
    }
}
