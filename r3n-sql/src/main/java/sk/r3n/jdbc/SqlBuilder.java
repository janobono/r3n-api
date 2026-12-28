/*
 * Copyright 2016 janobono. All rights reserved.
 * Use of this source code is governed by a Apache 2.0
 * license that can be found in the LICENSE file.
 */
package sk.r3n.jdbc;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import sk.r3n.sql.*;
import sk.r3n.sql.Query.Delete;
import sk.r3n.sql.Query.Insert;
import sk.r3n.sql.Query.Select;
import sk.r3n.sql.Query.Update;
import sk.r3n.sql.impl.ColumnBase;
import sk.r3n.sql.impl.ColumnFunction;
import sk.r3n.sql.impl.ColumnSelect;

import java.sql.Date;
import java.sql.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sql builder base class.
 *
 * @author janobono
 * @since 18 August 2014
 */
public abstract class SqlBuilder {

    private static final Logger LOGGER = LoggerFactory.getLogger(SqlBuilder.class);

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{(\\d+)}");

    /**
     * Transforms definition to representation.
     *
     * @param sequence Sequence definition object.
     * @return Sql next value from sequence representation.
     */
    public abstract Sql nextVal(Sequence sequence);

    /**
     * Transforms definition to representation.
     *
     * @param select Select definition object.
     * @return Sql select representation.
     */
    public Sql select(final Select select) {
        final Sql sql = new Sql();
        if (select.getSubSelects() != null && select.getSubSelects().length > 0) {
            final Map<String, Integer> indexMap = new HashMap<>();
            if (select.getCount()) {
                selectStartCount(select, sql);
            }
            if (select.getPagination()) {
                selectStartPagination(select, sql);
            }
            for (final Select subSelect : select.getSubSelects()) {
                int index = 0;
                for (final Column column : subSelect.getColumns()) {
                    indexMap.put(column.columnId(), index);
                    index++;
                }
            }
            sql.SELECT();
            if (select.getDistinct()) {
                sql.DISTINCT();
            }
            for (int i = 0; i < select.getColumns().length; i++) {
                final Column column = select.getColumns()[i];
                indexMap.put(column.columnId(), i);
                sql.append("col").append(Integer.toString(indexMap.get(column.columnId())));
                if (i < select.getColumns().length - 1) {
                    sql.append(",");
                }
                sql.append(" ");
            }
            selectSubSelectsStart(select, sql);
            for (int i = 0; i < select.getSubSelects().length; i++) {
                final Select subSelect = select.getSubSelects()[i];
                sql.append(selectSQL(subSelect));
                if (i < select.getSubSelects().length - 1) {
                    sql.append(" ").append(select.getDataSetOperator().name().replaceAll("_", " ")).append(" ");
                }
            }
            selectSubSelectsEnd(select, sql);
            if (select.getCriteriaManager().isCriteria()) {
                sql.append(" ").WHERE().append(criteriaManagerSQL(false, select.getCriteriaManager(), indexMap));
            }
            if (select.getGroupByColumns() != null && select.getGroupByColumns().length > 0) {
                sql.append(" ").GROUP_BY();
                for (int i = 0; i < select.getGroupByColumns().length; i++) {
                    final Column column = select.getGroupByColumns()[i];
                    sql.append(columnSQL(false, column, indexMap));
                    if (i < select.getGroupByColumns().length - 1) {
                        sql.append(",");
                    }
                    sql.append(" ");
                }
            }
            if (select.getHavingCriterion() != null) {
                sql.append(" ").HAVING().append(criterionSQL(false, select.getHavingCriterion(), indexMap));
            }
            if (!select.getOrderCriteria().isEmpty()) {
                sql.append(" ").ORDER_BY();
                for (int i = 0; i < select.getOrderCriteria().size(); i++) {
                    final OrderCriterion orderCriterion = select.getOrderCriteria().get(i);
                    sql.append(columnSQL(false, orderCriterion.column(), indexMap)).append(" ").append(orderCriterion.order().name());
                    if (i < select.getOrderCriteria().size() - 1) {
                        sql.append(",");
                    }
                    sql.append(" ");
                }
            }
            if (select.getCount()) {
                selectEndCount(select, sql);
            }
            if (select.getPagination()) {
                selectEndPagination(select, sql);
            }
        } else {
            sql.append(selectSQL(select));
        }
        return sql;
    }

    protected abstract void selectSubSelectsStart(Select select, Sql sql);

    protected abstract void selectSubSelectsEnd(Select select, Sql sql);

    /**
     * Transforms definition to representation.
     *
     * @param insert Insert definition object.
     * @return Sql insert representation.
     */
    public Sql insert(final Insert insert) {
        final Sql sql = new Sql();
        insertStartReturning(insert, sql);
        sql.INSERT().INTO().append(tableSQL(true, insert.getTable())).append(" (");
        for (int index = 0; index < insert.getColumns().length; index++) {
            final Column column = insert.getColumns()[index];

            sql.append(columnSQL(true, column, null));
            if (index < insert.getColumns().length - 1) {
                sql.append(", ");
            }
        }
        sql.append(") ").VALUES().append("(");
        for (int index = 0; index < insert.getColumns().length; index++) {
            final Column column = insert.getColumns()[index];
            final Object value = insert.getValues()[index];
            sql.append(valueSQL(true, column, value, null));
            if (index < insert.getColumns().length - 1) {
                sql.append(", ");
            }
        }
        sql.append(")");
        insertEndReturning(insert, sql);
        return sql;
    }

    protected abstract void insertStartReturning(Insert insert, Sql sql);

    protected abstract void insertEndReturning(Insert insert, Sql sql);

    /**
     * Transforms definition to representation.
     *
     * @param update Update definition object.
     * @return Sql update representation.
     */
    public Sql update(final Update update) {
        final Sql sql = new Sql();
        sql.UPDATE().append(tableSQL(true, update.getTable())).append(" ").SET();
        for (int index = 0; index < update.getColumns().length; index++) {
            final Column column = update.getColumns()[index];
            final Object value = update.getValues()[index];
            sql.append(columnSQL(true, column, null)).append(" = ").append(valueSQL(true, column, value, null));
            if (index < update.getColumns().length - 1) {
                sql.append(", ");
            }
        }
        if (update.getCriteriaManager().isCriteria()) {
            sql.append(" ").WHERE().append(criteriaManagerSQL(true, update.getCriteriaManager(), null));
        }
        return sql;
    }

    /**
     * Transforms definition to representation.
     *
     * @param delete Delete definition object.
     * @return Sql delete representation.
     */
    public Sql delete(final Delete delete) {
        final Sql sql = new Sql();
        sql.DELETE().FROM().append(tableSQL(true, delete.getTable()));
        if (delete.getCriteriaManager().isCriteria()) {
            sql.append(" ").WHERE().append(criteriaManagerSQL(true, delete.getCriteriaManager(), null));
        }
        return sql;
    }

    protected String tableSQL(final boolean onlyName, final Table table) {
        final StringBuilder sw = new StringBuilder();
        sw.append(table.name());
        if (!onlyName) {
            sw.append(" ").append(table.alias());
        }
        return sw.toString();
    }

    protected Sql valueSQL(final boolean onlyName, final Column column, final Object value, final Map<String, Integer> indexMap) {
        final Sql sql = new Sql();
        if (value instanceof Sequence) {
            sql.append(sequenceSQL((Sequence) value));
        } else if (value instanceof Column) {
            sql.append(columnSQL(onlyName, (Column) value, indexMap));
        } else {
            if (value != null) {
                sql.addParam(column.dataType(), value);
                sql.append("?");
            } else {
                sql.append("null");
            }
        }
        return sql;
    }

    protected abstract String sequenceSQL(Sequence sequence);

    protected Sql columnSQL(final boolean onlyName, final Column column, final Map<String, Integer> indexMap) {
        final Sql sql = new Sql();
        if (indexMap != null) {
            sql.append("col").append(Integer.toString(indexMap.get(column.columnId())));
        } else {
            if (column instanceof final ColumnFunction columnFunction) {
                if (columnFunction.members() != null) {
                    final Sql[] members = new Sql[columnFunction.members().length];
                    for (int index = 0; index < members.length; index++) {
                        members[index] = columnSQL(onlyName, columnFunction.members()[index], indexMap);
                    }
                    sql.append(templateSQL(columnFunction.function(), members));
                } else {
                    sql.append(columnFunction.function());
                }
            } else if (column instanceof final ColumnSelect columnSelect) {
                sql.append("(").append(selectSQL(columnSelect.select())).append(")");
            } else {
                final ColumnBase columnBase = (ColumnBase) column;
                if (!onlyName && columnBase.table() != null) {
                    sql.append(columnBase.table().alias()).append(".");
                }
                sql.append(columnBase.name());
            }
        }
        return sql;
    }

    /**
     * Replaces placeholders {0}, {1}, ... with sql fragments. Everything else, quotes included, stays as it is.
     * Parameters are added in the order in which the fragments are used.
     *
     * @param template  Template with placeholders.
     * @param fragments Sql fragments.
     * @return Sql representation.
     */
    protected Sql templateSQL(final String template, final Sql... fragments) {
        final Sql sql = new Sql();
        final Matcher matcher = PLACEHOLDER.matcher(template);
        int position = 0;
        while (matcher.find()) {
            sql.append(template.substring(position, matcher.start()));
            final int index = Integer.parseInt(matcher.group(1));
            if (index < fragments.length) {
                sql.append(fragments[index]);
            } else {
                sql.append(matcher.group());
            }
            position = matcher.end();
        }
        sql.append(template.substring(position));
        return sql;
    }

    protected Sql selectSQL(final Select select) {
        final Sql sql = new Sql();
        if (select.getCount()) {
            selectStartCount(select, sql);
        }
        if (select.getPagination()) {
            selectStartPagination(select, sql);
        }
        sql.SELECT();
        if (select.getDistinct()) {
            sql.DISTINCT();
        }
        for (int index = 0; index < select.getColumns().length; index++) {
            final Column column = select.getColumns()[index];
            sql.append(columnSQL(false, column, null)).append(" as col").append(Integer.toString(index));
            if (index < select.getColumns().length - 1) {
                sql.append(",");
            }
            sql.append(" ");
        }
        sql.FROM().append(tableSQL(false, select.getTable())).append(" ");
        select.getJoinCriteria().stream().peek(
                (joinCriterion) -> sql.append(" ").append(joinCriterion.getJoin().name().replaceAll("_", " "))
        ).peek(
                (joinCriterion) -> sql.append(" ").JOIN().append(tableSQL(false, joinCriterion.getTable())).append(" ").ON()
        ).forEachOrdered((joinCriterion) -> {
            sql.append(criteriaManagerSQL(false, joinCriterion.getCriteriaManager(), null));
        });
        if (select.getCriteriaManager().isCriteria()) {
            sql.append(" ").WHERE().append(criteriaManagerSQL(false, select.getCriteriaManager(), null));
        }
        if (select.getGroupByColumns() != null && select.getGroupByColumns().length > 0) {
            sql.append(" ").GROUP_BY();
            for (int i = 0; i < select.getGroupByColumns().length; i++) {
                final Column column = select.getGroupByColumns()[i];
                sql.append(columnSQL(false, column, null));
                if (i < select.getGroupByColumns().length - 1) {
                    sql.append(",");
                }
                sql.append(" ");
            }
        }
        if (select.getHavingCriterion() != null) {
            sql.append(" ").HAVING().append(criterionSQL(false, select.getHavingCriterion(), null));
        }
        if (!select.getOrderCriteria().isEmpty()) {
            sql.append(" ").ORDER_BY();
            for (int i = 0; i < select.getOrderCriteria().size(); i++) {
                final OrderCriterion orderCriterion = select.getOrderCriteria().get(i);
                sql.append(columnSQL(false, orderCriterion.column(), null)).append(" ").append(orderCriterion.order().name());
                if (i < select.getOrderCriteria().size() - 1) {
                    sql.append(",");
                }
                sql.append(" ");
            }
        }
        if (select.getCount()) {
            selectEndCount(select, sql);
        }
        if (select.getPagination()) {
            selectEndPagination(select, sql);
        }
        return sql;
    }

    protected abstract void selectStartCount(Select select, Sql sql);

    protected abstract void selectStartPagination(Select select, Sql sql);

    protected abstract void selectEndCount(Select select, Sql sql);

    protected abstract void selectEndPagination(Select select, Sql sql);

    protected Sql criteriaManagerSQL(final boolean onlyName, final CriteriaManager criteriaManager, final Map<String, Integer> indexMap) {
        final Sql sql = new Sql();
        Criteria lastCriteria = null;
        for (final Criteria criteria : criteriaManager.getCriteriaList()) {
            if (criteria.isCriteria()) {
                if (lastCriteria != null) {
                    sql.append(" ").append(lastCriteria.getOperator().name()).append(" ");
                }
                sql.append(criteriaSQL(onlyName, criteria, indexMap));
                lastCriteria = criteria;
            }
        }
        return sql;
    }

    protected Sql criteriaSQL(final boolean onlyName, final Criteria criteria, final Map<String, Integer> indexMap) {
        final Sql sql = new Sql();
        CriteriaContent lastCriteriaContent = null;
        boolean criteriaSequence = false;
        sql.append("(");
        for (final CriteriaContent criteriaContent : criteria.getContent()) {
            if (criteriaContent instanceof Criterion) {
                if (lastCriteriaContent != null) {
                    if (criteriaSequence) {
                        sql.append(")");
                        criteriaSequence = false;
                    }
                    sql.append(" ").append(lastCriteriaContent.getOperator().name()).append(" ");
                }
                sql.append(criterionSQL(onlyName, (Criterion) criteriaContent, indexMap));
                lastCriteriaContent = criteriaContent;
            } else {
                final Criteria subCriteria = (Criteria) criteriaContent;
                if (subCriteria.isCriteria()) {
                    if (lastCriteriaContent != null) {
                        sql.append(" ").append(lastCriteriaContent.getOperator().name()).append(" ");
                    }
                    if (!criteriaSequence) {
                        sql.append("(");
                        criteriaSequence = true;
                    }
                    sql.append(criteriaSQL(onlyName, subCriteria, indexMap));
                    lastCriteriaContent = subCriteria;
                }
            }
        }
        if (criteriaSequence) {
            sql.append(")");
        }
        sql.append(")");
        return sql;
    }

    protected Sql criterionSQL(final boolean onlyName, final Criterion criterion, final Map<String, Integer> indexMap) {
        final Sql sql = new Sql();
        if (criterion.getCondition() == Condition.DIRECT) {
            sql.append((String) criterion.getValue());
        } else {
            if (criterion.getValue() instanceof Select) {
                sql.append(columnSQL(onlyName, criterion.getColumn(), indexMap)).append(" ").append(criterion.getCondition().condition());
                sql.append(" (").append(selectSQL((Select) criterion.getValue())).append(")");
            } else if (criterion.getValue() instanceof final Column valueColumn) {
                if (criterion.getRepresentation() == null) {
                    sql.append(columnSQL(onlyName, criterion.getColumn(), indexMap)).append(" ").append(criterion.getCondition().condition()).append(" ");
                    sql.append(columnSQL(onlyName, valueColumn, indexMap));
                } else {
                    sql.append(templateSQL(criterion.getRepresentation(),
                            columnSQL(onlyName, criterion.getColumn(), indexMap),
                            new Sql().append(criterion.getCondition().condition()),
                            columnSQL(onlyName, valueColumn, indexMap)));
                }
            } else {
                if (criterion.getRepresentation() == null) {
                    checkValue(criterion);
                    sql.append(columnSQL(onlyName, criterion.getColumn(), indexMap)).append(" ").append(criterion.getCondition().condition()).append(" ");
                    if (criterion.getValue() != null) {
                        if (criterion.getValue() instanceof Collection<?> || criterion.getValue() instanceof Object[]) {
                            final Object[] valueArray;
                            if (criterion.getValue() instanceof Collection<?>) {
                                valueArray = ((Collection<?>) criterion.getValue()).toArray();
                            } else {
                                valueArray = (Object[]) criterion.getValue();
                            }
                            sql.append("(");
                            for (int index = 0; index < valueArray.length; index++) {
                                final Object val = valueArray[index];
                                sql.addParam(criterion.getColumn().dataType(), val);
                                sql.append("?");
                                if (index < valueArray.length - 1) {
                                    sql.append(", ");
                                }
                            }
                            sql.append(")");
                        } else {
                            sql.addParam(criterion.getColumn().dataType(), criterion.getValue());
                            sql.append("?");
                        }
                    }
                } else {
                    final Sql column = columnSQL(onlyName, criterion.getColumn(), indexMap);
                    final Sql condition = new Sql().append(criterion.getCondition().condition());
                    if (criterion.getValue() != null) {
                        final Sql value = new Sql().addParam(criterion.getColumn().dataType(), criterion.getValue()).append("?");
                        sql.append(templateSQL(criterion.getRepresentation(), column, condition, value));
                    } else {
                        sql.append(templateSQL(criterion.getRepresentation(), column, condition));
                    }
                }
            }
        }
        return sql;
    }

    private boolean isEmptyList(final Criterion criterion) {
        if (criterion.getCondition() != Condition.IN && criterion.getCondition() != Condition.NOT_IN) {
            return false;
        }
        return criterion.getValue() instanceof final Collection<?> collection && collection.isEmpty()
                || criterion.getValue() instanceof final Object[] array && array.length == 0;
    }

    private void checkValue(final Criterion criterion) {
        if (criterion.getValue() == null
                && criterion.getCondition() != Condition.IS_NULL
                && criterion.getCondition() != Condition.IS_NOT_NULL) {
            throw new IllegalArgumentException("Condition " + criterion.getCondition() + " on column "
                    + criterion.getColumn().columnId() + " needs a value, use IS_NULL or IS_NOT_NULL to compare with null");
        }
        if (isEmptyList(criterion)) {
            throw new IllegalArgumentException("Condition " + criterion.getCondition() + " on column "
                    + criterion.getColumn().columnId() + " needs at least one value, the list is empty");
        }
    }

    public Object[] getRow(final ResultSet resultSet, final DataType... dataTypes) throws SQLException {
        final Object[] result = new Object[dataTypes.length];
        for (int i = 0; i < result.length; i++) {
            result[i] = getColumn(resultSet, i + 1, dataTypes[i]);
        }
        return result;
    }

    public Object getColumn(final ResultSet resultSet, final int index, final DataType dataType) throws SQLException {
        Object result = null;
        if (resultSet.getObject(index) != null) {
            switch (dataType) {
                case BOOLEAN -> result = resultSet.getBoolean(index);
                case STRING -> result = resultSet.getString(index);
                case SHORT -> result = resultSet.getShort(index);
                case INTEGER -> result = resultSet.getInt(index);
                case LONG -> result = resultSet.getLong(index);
                case BIG_DECIMAL -> result = resultSet.getBigDecimal(index);
                case DATE -> result = resultSet.getDate(index).toLocalDate();
                case TIME -> result = resultSet.getTime(index).toLocalTime();
                case TIME_STAMP -> result = resultSet.getTimestamp(index).toLocalDateTime();
                case BLOB -> result = resultSet.getBytes(index);
            }
        }
        return result;
    }

    public void setParams(final PreparedStatement preparedStatement, final SqlParam[] params) throws SQLException {
        int i = 1;
        for (final SqlParam param : params) {
            setParam(preparedStatement, i++, param);
        }
    }

    public void setParam(final PreparedStatement preparedStatement, final int index, final SqlParam param) throws SQLException {
        if (param.value() != null) {
            switch (param.dataType()) {
                case BLOB -> preparedStatement.setBytes(index, (byte[]) param.value());
                case DATE -> preparedStatement.setDate(index, Date.valueOf(((LocalDate) param.value())));
                case TIME -> preparedStatement.setTime(index, Time.valueOf(((LocalTime) param.value())));
                case TIME_STAMP ->
                        preparedStatement.setTimestamp(index, Timestamp.valueOf(((LocalDateTime) param.value())));
                default -> preparedStatement.setObject(index, param.value());
            }
        } else {
            preparedStatement.setNull(index, Types.NULL);
        }
    }
}
