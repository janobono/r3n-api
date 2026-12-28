package sk.r3n.jdbc;

import org.junit.jupiter.api.Test;
import sk.r3n.sql.*;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sql that differs between databases.
 */
class DialectTest {

    private static final Table HOTEL = new Table("hotel", "t1");
    private static final Column ID = Column.column("id", DataType.LONG, HOTEL);
    private static final Column NAME = Column.column("name", DataType.STRING, HOTEL);
    private static final Sequence SEQUENCE = new Sequence("sq_hotel");

    private final SqlBuilder postgres = new PostgreSqlBuilder();
    private final SqlBuilder oracle = new OraSqlBuilder();

    private static void assertSql(final Sql sql, final String expected, final Object... params) {
        assertThat(sql.toSql()).isEqualToNormalizingWhitespace(expected);
        assertThat(sql.getParamsObjects()).containsExactly(params);
    }

    @Test
    void nextVal() {
        assertSql(postgres.nextVal(SEQUENCE), "select nextval('sq_hotel')");
        assertSql(oracle.nextVal(SEQUENCE), "select sq_hotel.nextval from dual");
    }

    @Test
    void insert() {
        final Query.Insert insert = Query.INSERT().INTO(HOTEL, ID, NAME).VALUES(SEQUENCE, "a");
        assertSql(postgres.insert(insert), "insert into hotel (id, name) values (nextval('sq_hotel'), ?)", "a");
        assertSql(oracle.insert(insert), "insert into hotel (id, name) values (sq_hotel.nextval, ?)", "a");
    }

    @Test
    void insertReturning() {
        final Query.Insert insert = Query.INSERT().INTO(HOTEL, ID, NAME).VALUES(SEQUENCE, "a").RETURNING(ID);
        assertSql(postgres.insert(insert), "insert into hotel (id, name) values (nextval('sq_hotel'), ?) returning id", "a");
        assertSql(oracle.insert(insert),
                "begin insert into hotel (id, name) values (sq_hotel.nextval, ?) returning id into ?;end;", "a");
    }

    @Test
    void page() {
        final Query.Select select = Query.SELECT(ID, NAME).page(2, 10).FROM(HOTEL).WHERE(NAME, Condition.LIKE, "a%").ORDER_BY(ID, Order.ASC);
        final String inner = "select t1.id as col0, t1.name as col1 from hotel t1 where (t1.name like ?) order by t1.id ASC ";
        assertSql(postgres.select(select),
                "select * from (" + inner + ") as paginated_result limit ? offset ?", "a%", 10, 20);
        assertSql(oracle.select(select),
                "select col0, col1 from (select col0, col1, rownum rnm from (" + inner + ") where rownum <= ?) where rnm >= ?",
                "a%", 30, 21);
    }

    @Test
    void count() {
        final Query.Select select = Query.SELECT(ID).COUNT().FROM(HOTEL);
        assertSql(postgres.select(select), "select count(*) from (select t1.id as col0 from hotel t1 ) as count_result");
        assertSql(oracle.select(select), "select count(*) from (select t1.id as col0 from hotel t1 )");
    }

    @Test
    void union() {
        final Query.Select select = Query.SELECT(ID)
                .FROM(Query.SELECT(ID).FROM(HOTEL).WHERE(ID, Condition.EQUALS, 1L), Query.SELECT(ID).FROM(HOTEL))
                .WHERE(ID, Condition.MORE, 0L).ORDER_BY(ID, Order.ASC);
        final String inner = "select t1.id as col0 from hotel t1 where (t1.id = ?) UNION ALL select t1.id as col0 from hotel t1 ";
        assertSql(postgres.select(select),
                "select col0 from (" + inner + ") as union_result where (col0 > ?) order by col0 ASC ", 1L, 0L);
        assertSql(oracle.select(select), "select col0 from (" + inner + ") where (col0 > ?) order by col0 ASC ", 1L, 0L);
    }
}
