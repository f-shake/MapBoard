package com.fshake.mapboard.domain.style

/**
 * 一个图层要怎么上色。
 *
 * 三种形态对应 `layers.json` 里真实出现的三种写法：
 * raw JSON（控规地块，347 KB）、唯一值（10 个图层）、只有默认符号（其余）。
 */
sealed interface RendererPlan {
    /** `UseRawJson=true`：原样交给 `Renderer.fromJsonOrNull`，其他字段一律不看。 */
    data class RawJson(val json: String) : RendererPlan

    /** 唯一值渲染器。 */
    data class UniqueValues(
        val fieldNames: List<String>,
        val entries: List<Entry>,
        val defaultSymbol: SymbolSpec,
    ) : RendererPlan {
        /**
         * 一条唯一值。[values] 已按字段类型转换过（整数就传 Int），
         * 因为 Esri 的唯一值匹配是按值相等比较的，字符串 `"120201"` 匹配不到整数 120201。
         */
        data class Entry(
            val label: String,
            val values: List<Any>,
            val symbol: SymbolSpec,
        )
    }

    /** 没有自定义符号：整层用默认符号。 */
    data class DefaultOnly(val symbol: SymbolSpec) : RendererPlan
}
