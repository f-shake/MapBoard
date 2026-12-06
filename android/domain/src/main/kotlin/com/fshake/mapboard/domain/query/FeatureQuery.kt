package com.fshake.mapboard.domain.query

/** 一个筛选条件：字段 + 运算符 + 值（值一律字符串，构建时按运算符决定要不要加引号）。 */
data class QueryCondition(val field: String, val op: QueryOperator, val value: String)

/** 多条件之间的连接方式。 */
enum class QueryConnector { AND, OR }

/** 一次属性筛选。 */
data class FeatureQuery(
    val conditions: List<QueryCondition> = emptyList(),
    val connector: QueryConnector = QueryConnector.AND,
) {
    val isEmpty: Boolean get() = conditions.isEmpty()

    companion object {
        /** 条件数量上限：再多就不是“筛一下”，而是该去桌面端做查询了。 */
        const val MAX_CONDITIONS = 5
    }
}

/** 支持的运算符；`textOps` 决定值要不要加引号。 */
enum class QueryOperator(val textOp: Boolean) {
    EQUALS(true),
    NOT_EQUALS(true),
    GREATER(false),
    LESS(false),
    GREATER_OR_EQUAL(false),
    LESS_OR_EQUAL(false),
    CONTAINS(true),
    STARTS_WITH(true),
}
