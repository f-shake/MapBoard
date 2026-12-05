package com.fshake.mapboard.domain.style

import com.fshake.mapboard.contract.color.MbColor

/**
 * 一条标注的纯规格，两种形态。
 *
 * [Fields]：按 `LabelInfo` 的 18 个可映射键逐条构造（`UseRawJson` 为 false 时的常规路径）。
 * [RawJson]：`UseRawJson` 为 true 且 `RawJson` 非空时，整条交给 Esri 的
 * `LabelDefinition.fromJsonOrNull`，不再逐键翻译。
 *
 * 与 `LabelInfo` 的差别：`minScale` 已经换算成“null 表示不限制”，整数枚举已经钳到合法范围——
 * `EsriStyleFactory` 拿到它之后不需要再做任何判断。
 */
sealed interface LabelSpec {

    data class Fields(
        val expression: String,
        val whereClause: String,
        val minScale: Double?,
        val layout: Int,
        val deconfliction: Int,
        val repeatDistance: Double,
        val allowRepeat: Boolean,
        val allowOverlap: Boolean,
        val fontColor: MbColor,
        val fontSize: Double,
        val fontFamily: String?,
        val bold: Boolean,
        val italic: Boolean,
        val haloColor: MbColor,
        val haloWidth: Double,
        val backgroundColor: MbColor,
        val outlineColor: MbColor,
        val outlineWidth: Double,
        /**
         * `UseRawJson` 为 true 但 `RawJson` 缺失或为空，退化成按键构造。
         * 调用方（`:data`）据此记一条警告，避免“声明走 JSON 却悄悄走了别的路”无人知晓。
         */
        val degradedFromRawJson: Boolean = false,
    ) : LabelSpec

    /** 原样交给 Esri 的标注 JSON。 */
    data class RawJson(val json: String) : LabelSpec
}
