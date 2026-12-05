package com.fshake.mapboard.domain.style

import com.fshake.mapboard.contract.layers.FieldInfo
import com.fshake.mapboard.contract.layers.FieldInfoType
import com.fshake.mapboard.contract.layers.UniqueValueRendererInfo
import com.fshake.mapboard.domain.model.GeometryKind

/**
 * `UniqueValueRendererInfo` 到 [RendererPlan] 的翻译。
 *
 * 与 .NET `StyleUtility.ApplyRenderer` 对齐的三个细节：
 * 1. 多字段用 `|` 连接，键与值两侧都这么写（样本：`TypeID|GHZT` + `120201|10`）；
 * 2. 键按字段类型转换后再交给 Esri，否则整数唯一值永远匹配不上；
 * 3. 空串与字面量 `（空）` 都归一成空串（桌面端的历史写法）。
 */
object RendererPlanner {

    /** 值文本里“空”的两种写法。 */
    private const val EMPTY_MARKER = "（空）"

    fun plan(
        info: UniqueValueRendererInfo,
        fields: List<FieldInfo>,
        kind: GeometryKind,
    ): RendererPlan {
        val rawJson = info.rawJson
        if (info.useRawJson && !rawJson.isNullOrBlank()) {
            return RendererPlan.RawJson(rawJson)
        }
        val defaultSymbol = info.defaultSymbol?.let { SymbolPlanner.plan(it, kind) }
            ?: SymbolPlanner.defaultFor(kind)
        val fieldNames = splitFields(info.keyFieldName)
        val entries = if (fieldNames.isEmpty()) {
            emptyList()
        } else {
            info.symbols.mapNotNull { (key, symbol) -> toEntry(key, symbol, fieldNames, fields, kind) }
        }
        return if (entries.isEmpty()) {
            RendererPlan.DefaultOnly(defaultSymbol)
        } else {
            RendererPlan.UniqueValues(
                fieldNames = fieldNames,
                entries = entries,
                defaultSymbol = defaultSymbol,
            )
        }
    }

    /** `A|B` → [A, B]；空或只有分隔符时返回空表。 */
    fun splitFields(raw: String?): List<String> = raw
        ?.split('|')
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        ?: emptyList()

    private fun toEntry(
        key: String,
        symbolInfo: com.fshake.mapboard.contract.layers.SymbolInfo,
        fieldNames: List<String>,
        fields: List<FieldInfo>,
        kind: GeometryKind,
    ): RendererPlan.UniqueValues.Entry? {
        val parts = key.split('|').map { it.trim() }
        if (parts.size != fieldNames.size) {
            // 键的段数与字段数对不上时，Esri 侧的匹配一定错；宁可退回默认符号
            return null
        }
        val values = parts.mapIndexed { index, raw ->
            convert(normalize(raw), typeOf(fieldNames[index], fields)) ?: return null
        }
        return RendererPlan.UniqueValues.Entry(
            label = key,
            values = values,
            symbol = SymbolPlanner.plan(symbolInfo, kind),
        )
    }

    private fun typeOf(fieldName: String, fields: List<FieldInfo>): Int =
        fields.firstOrNull { it.name == fieldName }?.type ?: FieldInfoType.TEXT.value

    private fun normalize(raw: String): String =
        if (raw.isEmpty() || raw == EMPTY_MARKER) "" else raw

    /**
     * 按字段类型把文本转成 Esri 比较时用的对象。
     *
     * 返回 null 表示“这一条没法用”（例如整数列写了个中文），调用方丢弃该条而不是崩掉。
     * 日期列保持字符串：真实样本里没有日期唯一值，把解析规则猜错反而更糟。
     */
    private fun convert(raw: String, fieldType: Int): Any? = when (fieldType) {
        FieldInfoType.INTEGER.value -> if (raw.isEmpty()) "" else raw.toIntOrNull() ?: raw.toLongOrNull()
        FieldInfoType.FLOAT.value -> if (raw.isEmpty()) "" else raw.toDoubleOrNull()
        else -> raw
    }
}
