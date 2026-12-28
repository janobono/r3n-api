package sk.r3n.jdbc;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import sk.r3n.sql.*;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Sql shared by all databases, whitespace is normalized before it is compared.
 */
class SqlBuilderTest {

    private static final Table HOTEL = new Table("hotel", "t1");
    private static final Table CITY = new Table("city", "t2");

    private static final Column ID = Column.column("id", DataType.LONG, HOTEL);
    private static final Column NAME = Column.column("name", DataType.STRING, HOTEL);
    private static final Column CITY_ID = Column.column("city_id", DataType.LONG, HOTEL);
    private static final Column CITY_PK = Column.column("id", DataType.LONG, CITY);
    private static final Column CITY_NAME = Column.column("name", DataType.STRING, CITY);

    private final SqlBuilder sqlBuilder = new PostgreSqlBuilder();

    private static void assertSql(final Sql sql, final String expected, final Object... params) {
        assertThat(sql.toSql()).isEqualToNormalizingWhitespace(expected);
        assertThat(sql.getParamsObjects()).containsExactly(params);
    }

    private void assertWhere(final Query.Select select, final String expected, final Object... params) {
        assertSql(sqlBuilder.select(select), "select t1.id as col0 from hotel t1 where " + expected, params);
    }

    private static Query.Select selectId() {
        return Query.SELECT(ID).FROM(HOTEL);
    }

    @Nested
    class Conditions {

        @ParameterizedTest
        @EnumSource(value = Condition.class, names = {"EQUALS", "EQUALS_MORE", "EQUALS_LESS", "EQUALS_NOT", "MORE", "LESS", "LIKE", "NOT_LIKE"})
        void valueIsBoundAsParameter(final Condition condition) {
            assertWhere(selectId().WHERE(NAME, condition, "x' or 1 = 1"),
                    "(t1.name " + condition.condition() + " ?)", "x' or 1 = 1");
        }

        @Test
        void nullChecks() {
            assertWhere(selectId().WHERE(NAME, Condition.IS_NULL, null).AND(CITY_ID, Condition.IS_NOT_NULL, null),
                    "(t1.name is null AND t1.city_id is not null )");
        }

        @ParameterizedTest
        @EnumSource(value = Condition.class, names = {"IS_NULL", "IS_NOT_NULL", "DIRECT"}, mode = EnumSource.Mode.EXCLUDE)
        void nullValueIsRejected(final Condition condition) {
            final Query.Select select = selectId().WHERE(NAME, condition, null);
            assertThatThrownBy(() -> sqlBuilder.select(select))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining(condition.name())
                    .hasMessageContaining("IS_NULL");
        }

        @Test
        void nullValueIsRejectedInUpdateDeleteAndHaving() {
            assertThatThrownBy(() -> sqlBuilder.update(Query.UPDATE(HOTEL).SET(NAME, "x").WHERE(ID, Condition.EQUALS, null)))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> sqlBuilder.delete(Query.DELETE().FROM(HOTEL).WHERE(ID, Condition.EQUALS, null)))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> sqlBuilder.select(selectId().GROUP_BY(ID).HAVING(ID, Condition.MORE, null)))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        @Test
        void listOfValues() {
            assertWhere(selectId().WHERE(ID, Condition.IN, List.of(1L, 2L)), "(t1.id in (?, ?))", 1L, 2L);
            assertWhere(selectId().WHERE(ID, Condition.NOT_IN, new Long[]{1L, 2L}), "(t1.id not in (?, ?))", 1L, 2L);
        }

        @ParameterizedTest
        @EnumSource(value = Condition.class, names = {"IN", "NOT_IN"})
        void emptyListIsRejected(final Condition condition) {
            for (final Object empty : new Object[]{List.of(), new Long[0]}) {
                assertThatThrownBy(() -> sqlBuilder.select(selectId().WHERE(ID, condition, empty)))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining(condition.name())
                        .hasMessageContaining("empty");
                assertThatThrownBy(() -> sqlBuilder.delete(Query.DELETE().FROM(HOTEL).WHERE(ID, condition, empty)))
                        .isInstanceOf(IllegalArgumentException.class);
            }
        }

        @Test
        void subSelect() {
            assertWhere(selectId().WHERE(CITY_ID, Condition.IN,
                            Query.SELECT(CITY_PK).FROM(CITY).WHERE(CITY_NAME, Condition.EQUALS, "Bratislava")),
                    "(t1.city_id in (select t2.id as col0 from city t2 where (t2.name = ?)))", "Bratislava");
        }

        @Test
        void direct() {
            assertWhere(selectId().WHERE(null, Condition.DIRECT, "t1.id = 1"), "(t1.id = 1)");
        }

        @Test
        void nestedGroups() {
            assertWhere(selectId().WHERE(ID, Condition.EQUALS, 1L)
                            .AND_IN().WHERE(NAME, Condition.EQUALS, "a").OR(NAME, Condition.EQUALS, "b").OUT(),
                    "(t1.id = ? AND ((t1.name = ? OR t1.name = ?)))", 1L, "a", "b");
        }

        @Test
        void nextGroup() {
            assertWhere(selectId().WHERE(ID, Condition.EQUALS, 1L).OR_NEXT().WHERE(ID, Condition.EQUALS, 2L),
                    "(t1.id = ?) OR (t1.id = ?)", 1L, 2L);
        }
    }

    @Nested
    class Templates {

        @Test
        void functionKeepsQuotes() {
            assertSql(sqlBuilder.select(Query
                            .SELECT(Column.column("n", DataType.STRING, "coalesce({0}, 'none', '')", NAME)).FROM(HOTEL)),
                    "select coalesce(t1.name, 'none', '') as col0 from hotel t1");
        }

        @Test
        void functionKeepsOtherBraces() {
            assertSql(sqlBuilder.select(Query
                            .SELECT(Column.column("n", DataType.STRING, "f({0}, '{1,2}', '{a}', {7})", NAME)).FROM(HOTEL)),
                    "select f(t1.name, '{1,2}', '{a}', {7}) as col0 from hotel t1");
        }

        @Test
        void functionWithoutMembers() {
            assertSql(sqlBuilder.select(Query
                            .SELECT(Column.column("n", DataType.STRING, "now()")).FROM(HOTEL)),
                    "select now() as col0 from hotel t1");
        }

        @Test
        void functionAddsParametersInOrderOfUse() {
            final Column first = Column.column("a", DataType.LONG, Query.SELECT(CITY_PK).FROM(CITY).WHERE(CITY_NAME, Condition.EQUALS, "a"));
            final Column second = Column.column("b", DataType.LONG, Query.SELECT(CITY_PK).FROM(CITY).WHERE(CITY_NAME, Condition.EQUALS, "b"));
            final Sql sql = sqlBuilder.select(Query
                    .SELECT(Column.column("n", DataType.LONG, "f({1}, {0}, {1})", first, second)).FROM(HOTEL));
            assertThat(sql.getParamsObjects()).containsExactly("b", "a", "b");
        }

        @Test
        void representationWithValue() {
            assertWhere(selectId().WHERE(NAME, Condition.LIKE, "grand%", "lower({0}) {1} lower({2}) escape '!'"),
                    "(lower(t1.name) like lower(?) escape '!')", "grand%");
        }

        @Test
        void representationWithColumn() {
            assertWhere(selectId().WHERE(NAME, Condition.EQUALS, CITY_NAME, "lower({0}) {1} lower({2})"),
                    "(lower(t1.name) = lower(t2.name))");
        }

        @Test
        void representationWithoutValue() {
            assertWhere(selectId().WHERE(NAME, Condition.IS_NULL, null, "trim({0}) {1}"), "(trim(t1.name) is null )");
        }
    }

    @Nested
    class Selects {

        @Test
        void joins() {
            assertSql(sqlBuilder.select(Query.SELECT(ID, CITY_NAME).FROM(HOTEL).INNER_JOIN(CITY, CITY_PK, CITY_ID)),
                    "select t1.id as col0, t2.name as col1 from hotel t1 INNER join city t2 on (t2.id = t1.city_id)");
            assertSql(sqlBuilder.select(selectId().LEFT_JOIN(CITY, CITY_PK, CITY_ID)),
                    "select t1.id as col0 from hotel t1 LEFT join city t2 on (t2.id = t1.city_id)");
            assertSql(sqlBuilder.select(selectId().RIGHT_JOIN(CITY, CITY_PK, CITY_ID)),
                    "select t1.id as col0 from hotel t1 RIGHT join city t2 on (t2.id = t1.city_id)");
            assertSql(sqlBuilder.select(selectId().FULL_JOIN(CITY, CITY_PK, CITY_ID)),
                    "select t1.id as col0 from hotel t1 FULL OUTER join city t2 on (t2.id = t1.city_id)");
        }

        @Test
        void distinctGroupHavingOrder() {
            assertSql(sqlBuilder.select(Query.SELECT(NAME).DISTINCT().FROM(HOTEL)
                            .GROUP_BY(NAME, CITY_ID).HAVING(NAME, Condition.MORE, "a")
                            .ORDER_BY(NAME, Order.ASC).ORDER_BY(CITY_ID, Order.DESC)),
                    "select distinct t1.name as col0 from hotel t1 group by t1.name, t1.city_id having t1.name > ? "
                            + "order by t1.name ASC, t1.city_id DESC", "a");
        }

        @Test
        void selectAsColumn() {
            assertSql(sqlBuilder.select(Query.SELECT(ID,
                            Column.column("city", DataType.STRING, Query.SELECT(CITY_NAME).FROM(CITY).WHERE(CITY_PK, Condition.EQUALS, CITY_ID))
                    ).FROM(HOTEL)),
                    "select t1.id as col0, (select t2.name as col0 from city t2 where (t2.id = t1.city_id)) as col1 from hotel t1");
        }
    }

    @Nested
    class Changes {

        @Test
        void update() {
            assertSql(sqlBuilder.update(Query.UPDATE(HOTEL).SET(NAME, "a").SET(CITY_ID, null).WHERE(ID, Condition.EQUALS, 1L)),
                    "update hotel set name = ?, city_id = null where (id = ?)", "a", 1L);
        }

        @Test
        void delete() {
            assertSql(sqlBuilder.delete(Query.DELETE().FROM(HOTEL).WHERE(ID, Condition.EQUALS, 1L)),
                    "delete from hotel where (id = ?)", 1L);
        }
    }
}
