package com.fshake.mapboard.domain.query

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 筛选条件翻译成 where 子句：转义、数值校验、字段名白名单、上限。
 */
class QueryWhereBuilderTest {

    private fun clause(vararg conditions: QueryCondition, connector: QueryConnector = QueryConnector.AND): String? =
        when (val result = QueryWhereBuilder.build(FeatureQuery(conditions.toList(), connector))) {
            is QueryWhereBuilder.Result.Built -> result.clause
            is QueryWhereBuilder.Result.Invalid -> error("不应判为非法：${result.reason}")
        }

    private fun invalid(vararg conditions: QueryCondition, connector: QueryConnector = QueryConnector.AND): Int? =
        when (val result = QueryWhereBuilder.build(FeatureQuery(conditions.toList(), connector))) {
            is QueryWhereBuilder.Result.Built -> null
            is QueryWhereBuilder.Result.Invalid -> result.index
        }

    @Test
    fun `empty query means no clause`() {
        assertEquals(null, clause())
    }

    @Test
    fun `numeric comparison has no quotes`() {
        val text = clause(QueryCondition("Area", QueryOperator.GREATER, "1000"))

        assertEquals("[Area] > 1000.0", text)
    }

    @Test
    fun `text equality is quoted and single quotes are doubled`() {
        val text = clause(QueryCondition("Name", QueryOperator.EQUALS, "O'Brien"))

        assertEquals("[Name] = 'O''Brien'", text)
    }

    @Test
    fun `contains becomes a like pattern`() {
        assertEquals("[Name] LIKE '%路%'", clause(QueryCondition("Name", QueryOperator.CONTAINS, "路")))
        assertEquals("[Name] LIKE '洪塘%'", clause(QueryCondition("Name", QueryOperator.STARTS_WITH, "洪塘")))
    }

    @Test
    fun `conditions are joined by the chosen connector`() {
        val text = clause(
            QueryCondition("Area", QueryOperator.GREATER, "100"),
            QueryCondition("Kind", QueryOperator.EQUALS, "公园"),
            connector = QueryConnector.AND,
        )

        assertEquals("[Area] > 100.0 AND [Kind] = '公园'", text)
    }

    @Test
    fun `or connector is honoured`() {
        val text = clause(
            QueryCondition("A", QueryOperator.LESS, "1"),
            QueryCondition("B", QueryOperator.LESS, "2"),
            connector = QueryConnector.OR,
        )

        assertEquals("[A] < 1.0 OR [B] < 2.0", text)
    }

    @Test
    fun `non numeric value in a numeric operator is rejected`() {
        assertEquals(0, invalid(QueryCondition("Area", QueryOperator.GREATER, "abc")))
    }

    @Test
    fun `field name injection is rejected`() {
        // 带上引号或空格的“字段名”会让整条语句变味，必须挡在值之外
        assertEquals(0, invalid(QueryCondition("Area] OR 1=1 --", QueryOperator.GREATER, "1")))
        assertEquals(0, invalid(QueryCondition("", QueryOperator.GREATER, "1")))
    }

    @Test
    fun `too long value is rejected`() {
        val long = "x".repeat(QueryWhereBuilder.MAX_VALUE_LENGTH + 1)

        assertEquals(0, invalid(QueryCondition("Name", QueryOperator.EQUALS, long)))
    }

    @Test
    fun `more than the maximum number of conditions is rejected`() {
        val conditions = (1..FeatureQuery.MAX_CONDITIONS + 1).map {
            QueryCondition("A$it", QueryOperator.GREATER, "$it")
        }

        assertEquals(FeatureQuery.MAX_CONDITIONS, invalid(*conditions.toTypedArray()))
    }

    @Test
    fun `chinese field names are allowed`() {
        // 老库里仍有中文名字段：走用户名时不该被判成非法
        assertTrue(QueryWhereBuilder.isValidFieldName("名称"))
        assertEquals("[名称] = '路口'", clause(QueryCondition("名称", QueryOperator.EQUALS, "路口")))
    }
}
