package com.fshake.mapboard.domain.model

/**
 * 属性表里一列的定义（显示名与“要不要显示”在规划时已经定好）。
 */
data class AttributeField(
    val name: String,
    val displayName: String,
    val type: AttributeFieldType,
)

/** 属性表用到的字段类型。OBJECT_ID / GUID 列不会出现在表里，保留枚举只为了能被过滤。 */
enum class AttributeFieldType {
    TEXT,
    INTEGER,
    FLOAT,
    DATE,
    DATE_TIME,
    BOOLEAN,
    OBJECT_ID,
    GUID,
    OTHER,
}

/** 属性表一行：[values] 与 [AttributePage.fields] 一一对应，且已经格式化好。 */
data class AttributeRow(
    val objectId: Long,
    val values: List<String>,
)

/**
 * 属性表的一页。
 *
 * [total] 是服务端给的要素总数（可能很大），界面只按页渲染，不把整表拉进内存。
 */
data class AttributePage(
    val fields: List<AttributeField>,
    val rows: List<AttributeRow>,
    val pageIndex: Int,
    val pageSize: Int,
    val total: Long,
) {
    val pageCount: Int get() = if (total <= 0) 0 else ((total + pageSize - 1) / pageSize).toInt()

    val hasPrevious: Boolean get() = pageIndex > 0

    val hasNext: Boolean get() = pageIndex + 1 < pageCount

    companion object {
        const val DEFAULT_PAGE_SIZE: Int = 50
        val PAGE_SIZE_OPTIONS: List<Int> = listOf(20, 50, 100, 200)

        fun empty(pageSize: Int = DEFAULT_PAGE_SIZE): AttributePage = AttributePage(
            fields = emptyList(),
            rows = emptyList(),
            pageIndex = 0,
            pageSize = pageSize,
            total = 0,
        )
    }
}
