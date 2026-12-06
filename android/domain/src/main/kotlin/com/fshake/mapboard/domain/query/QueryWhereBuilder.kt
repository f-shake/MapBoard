package com.fshake.mapboard.domain.query

/**
 * 把 [FeatureQuery] 翻译成 Esri 的 where 子句。
 *
 * 只做“字段 / 运算符 / 值”这一种形态，不拼任意 SQL：用户输入永远只进**值**的位置，
 * 字段名走白名单校验——否则一个带引号的字段名就能改掉整条语句的结构。
 *
 * 三条规则：
 * - 字段名只允许字母、数字、下划线与汉字（桌面端的非 ASCII 字段名转拼音入库，但老库里
 *   仍有中文名字段）；
 * - 文本值把单引号翻倍（SQL 标准转义），`%`、`_` 不转义：包含关系就是用户要的模糊匹配；
 * - 数值运算符的值得能解析成数字，否则这条条件直接判为非法，由调用方提示。
 */
object QueryWhereBuilder {

    sealed interface Result {
        /** 生成好的 where 子句；[query] 为空时 [clause] 为 null，表示“不加条件”。 */
        data class Built(val clause: String?) : Result

        /** 有非法条件；[index] 是第几条（0 起），[reason] 用于界面提示。 */
        data class Invalid(val index: Int, val reason: String) : Result
    }

    fun build(query: FeatureQuery): Result {
        if (query.conditions.isEmpty()) {
            return Result.Built(null)
        }
        if (query.conditions.size > FeatureQuery.MAX_CONDITIONS) {
            return Result.Invalid(
                FeatureQuery.MAX_CONDITIONS,
                "最多 ${FeatureQuery.MAX_CONDITIONS} 个条件",
            )
        }
        val parts = ArrayList<String>(query.conditions.size)
        query.conditions.forEachIndexed { index, condition ->
            val field = condition.field.trim()
            if (!isValidFieldName(field)) {
                return Result.Invalid(index, "字段名不合法")
            }
            val clause = when {
                condition.op.textOp -> {
                    if (condition.value.length > MAX_VALUE_LENGTH) {
                        return Result.Invalid(index, "值太长")
                    }
                    textClause(field, condition.op, condition.value)
                }

                else -> {
                    val number = condition.value.trim().toDoubleOrNull()
                        ?: return Result.Invalid(index, "请输入数字")
                    "${quote(field)} ${symbol(condition.op)} $number"
                }
            }
            parts += clause
        }
        return Result.Built(parts.joinToString(if (query.connector == QueryConnector.AND) " AND " else " OR "))
    }

    private fun textClause(field: String, op: QueryOperator, value: String): String = when (op) {
        QueryOperator.EQUALS -> "${quote(field)} = ${literal(value)}"
        QueryOperator.NOT_EQUALS -> "${quote(field)} <> ${literal(value)}"
        QueryOperator.CONTAINS -> "${quote(field)} LIKE ${literal("%$value%")}"
        QueryOperator.STARTS_WITH -> "${quote(field)} LIKE ${literal("$value%")}"
        // 文本运算符走不到数值分支；数值运算符也走不到这里，各自抛出即可
        else -> error("不支持的文本运算符：$op")
    }

    private fun symbol(op: QueryOperator): String = when (op) {
        QueryOperator.GREATER -> ">"
        QueryOperator.LESS -> "<"
        QueryOperator.GREATER_OR_EQUAL -> ">="
        QueryOperator.LESS_OR_EQUAL -> "<="
        else -> error("不支持的数值运算符：$op")
    }

    /** 字段名在这里只做“标识符”用：外面永远加方括号，避免与保留字冲突。 */
    private fun quote(field: String): String = "[$field]"

    /** SQL 字符串字面量：单引号翻倍。 */
    private fun literal(value: String): String = "'" + value.replace("'", "''") + "'"

    fun isValidFieldName(field: String): Boolean =
        field.isNotEmpty() && field.all { it.isLetterOrDigit() || it == '_' }

    /** 值的长度上限：筛选值不是备注，超过这个长度只可能是误输入。 */
    const val MAX_VALUE_LENGTH = 256
}
