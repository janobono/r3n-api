# r3n-api

A simple way to write SQL queries in Java. Queries are built from typed table and column objects and turned into plain
SQL with parameters, which you run with JDBC or Spring's `JdbcTemplate`. PostgreSQL and Oracle are supported.

If you can't or don't want to use [JPA](https://github.com/jakartaee/persistence), [jOOQ](https://www.jooq.org/) or
[Querydsl](https://github.com/querydsl/querydsl), `r3n-sql` is ready for you ;o)

- [r3n-sql](./r3n-sql), the library for writing SQL queries
- [r3n-maven-plugin](./r3n-maven-plugin/README.md), generates table, column, sequence and DTO classes from your database
- [r3n-example](./r3n-example/README.md), Spring Boot applications for PostgreSQL and Oracle

## foreword

In the summer of 2012 I met somebody nicknamed r3ner, who wanted to create a program. I didn't know where to start, but
because I am a Java developer, I wrote it all in Java, and this set of libraries was designed along the way. Originally
it also contained Swing components ([tag 1.0.0](https://github.com/janobono/r3n-api/tree/1.0.0/r3n/r3n-ui)); over time
it evolved into its current form. Some things are historical, but I don't want to delete them. Use it freely, copy it,
redistribute it or do whatever you need, the license is just a formality.

## build

You need:

- [JDK 25](https://adoptium.net/)
- [Maven](https://maven.apache.org/download.cgi)
- [Docker](https://www.docker.com/products/container-runtime), only for the integration tests

```bash
mvn clean install
```

This also runs the unit tests, which need no database. The integration tests start PostgreSQL and Oracle in containers.
The Oracle image is massive, so you may want to skip them:

```bash
mvn clean install -DskipITs
```

## install

The artifacts are not published to Maven Central. [Build](#build) the project first, which installs them into your local
Maven repository, then add the dependency:

```xml

<dependency>
    <groupId>sk.r3n</groupId>
    <artifactId>r3n-sql</artifactId>
    <version>8.0.1</version>
</dependency>
```

`r3n-sql` logs with [SLF4J](https://www.slf4j.org/) and expects `slf4j-api` to be provided by your application. Spring
Boot already contains it.

## usage

Choose the builder for your database:

| Database   | Builder                         |
|:-----------|:--------------------------------|
| PostgreSQL | `sk.r3n.jdbc.PostgreSqlBuilder` |
| Oracle     | `sk.r3n.jdbc.OraSqlBuilder`     |

Describe your tables and columns, or let the [r3n-maven-plugin](./r3n-maven-plugin/README.md) generate them:

```java
final SqlBuilder sqlBuilder = new PostgreSqlBuilder();

final Table hotel = new Table("hotel", "t1");
final Column id = Column.column("id", DataType.LONG, hotel);
final Column name = Column.column("name", DataType.STRING, hotel);
```

Then write a query and build it:

```java
final Sql sql = sqlBuilder.select(Query
        .SELECT(id, name).page(0, 10)
        .FROM(hotel)
        .WHERE(name, Condition.LIKE, "Grand%")
        .ORDER_BY(name, Order.ASC)
);
```

`sql.toSql()` returns the SQL text and `sql.getParamsObjects()` its parameters, here `Grand%`, `10` and `0`:

```sql
select *
from (select t1.id as col0, t1.name as col1 from hotel t1 where (t1.name like ?) order by t1.name ASC) as paginated_result
limit ? offset ?
```

Run it with plain JDBC:

```java
try (final PreparedStatement statement = connection.prepareStatement(sql.toSql())) {
    sqlBuilder.setParams(statement, sql.getParams().toArray(new SqlParam[0]));
    try (final ResultSet resultSet = statement.executeQuery()) {
        while (resultSet.next()) {
            final Object[] row = sqlBuilder.getRow(resultSet, DataType.LONG, DataType.STRING);
        }
    }
}
```

or with `JdbcTemplate`, as the
[PostgreSQL](./r3n-example/r3n-example-postgres/src/main/java/sk/r3n/example/dal/repository/HotelRepository.java) and
[Oracle](./r3n-example/r3n-example-ora/src/main/java/sk/r3n/example/dal/repository/HotelRepository.java) examples do.

Inserts, updates and deletes work the same way:

```java
final Sql insert = sqlBuilder.insert(Query
        .INSERT()
        .INTO(hotel, id, name)
        .VALUES(new Sequence("sq_hotel"), "Grand Hotel")
        .RETURNING(id)
);

final Sql update = sqlBuilder.update(Query
        .UPDATE(hotel)
        .SET(name, "New name")
        .WHERE(id, Condition.EQUALS, 1L)
);

final Sql delete = sqlBuilder.delete(Query
        .DELETE()
        .FROM(hotel)
        .WHERE(id, Condition.EQUALS, 1L)
);
```

With PostgreSQL, `RETURNING` gives you the value in a result set. With Oracle, it is an output parameter placed after
all the others, so you need a `CallableStatement`; see the Oracle example.

**An update or delete without `WHERE` changes every row in the table.**

Some details about conditions:

- comparing with `null` throws an `IllegalArgumentException`, use `Condition.IS_NULL` or `Condition.IS_NOT_NULL` instead
- `Condition.IN` and `Condition.NOT_IN` with an empty list throw it too, so check the list before you build the query

SQL functions are written as templates, where `{0}`, `{1}` and so on are replaced with the given columns:

```java
final Column note = Column.column("note", DataType.STRING, hotel);
final Column noteOrName = Column.column("note_or_name", DataType.STRING, "coalesce({0}, {1}, 'none')", note, name);
```

Table names, column names, templates and `Condition.DIRECT` go into the SQL as they are, so never build them from user
input.

## data types

| DataType    | Java type                 |
|:------------|:--------------------------|
| BOOLEAN     | `Boolean`                 |
| STRING      | `String`                  |
| SHORT       | `Short`                   |
| INTEGER     | `Integer`                 |
| LONG        | `Long`                    |
| BIG_DECIMAL | `java.math.BigDecimal`    |
| DATE        | `java.time.LocalDate`     |
| TIME        | `java.time.LocalTime`     |
| TIME_STAMP  | `java.time.LocalDateTime` |
| BLOB        | `byte[]`                  |

The plugin generates `java.io.File` for BLOB columns by default, which `SqlBuilder` can't read or write. Set its
`blobFile` parameter to `false` to get `byte[]`.

## license

[Apache License 2.0](./LICENSE)
