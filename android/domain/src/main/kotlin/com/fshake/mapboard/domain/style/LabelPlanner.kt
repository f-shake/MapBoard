package com.fshake.mapboard.domain.style

import com.fshake.mapboard.contract.layers.LabelDeconflictionStrategy
import com.fshake.mapboard.contract.layers.LabelInfo
import com.fshake.mapboard.contract.layers.LabelTextLayout

/**
 * `LabelInfo` 到 [LabelSpec] 的翻译。
 *
 * `UseRawJson` 为 true 且 `RawJson` 非空时整条走 JSON（[LabelSpec.RawJson]），
 * 其余情况按键构造（[LabelSpec.Fields]）；声明走 JSON 却拿不到 JSON 时退化为按键构造，
 * 并把 [LabelSpec.Fields.degradedFromRawJson] 置真，由 `:data` 记警告。
 *
 * 表达式一律当 Arcade 脚本处理：真实样本里是多行的 `IIf(...)`，原样传、不改写。
 * 走键构造时表达式为空返回 null——空标注在 Esri 侧会让整层标注失效，不如不建。
 */
object LabelPlanner {

    fun plan(info: LabelInfo): LabelSpec? {
        val rawJson = info.rawJson?.trim()
        if (info.useRawJson && !rawJson.isNullOrEmpty()) {
            return LabelSpec.RawJson(rawJson)
        }
        val expression = info.expression?.trim()
        if (expression.isNullOrEmpty()) {
            return null
        }
        return LabelSpec.Fields(
            expression = expression,
            whereClause = info.whereClause.trim(),
            minScale = if (info.minScale > 0) info.minScale else null,
            layout = layout(info.layout),
            deconfliction = deconfliction(info.deconflictionStrategy),
            repeatDistance = nonNegative(info.repeatDistance.toDouble()),
            allowRepeat = info.allowRepeat,
            allowOverlap = info.allowOverlap,
            fontColor = info.fontColor,
            fontSize = fontSize(info.fontSize),
            fontFamily = info.fontFamily?.takeIf { it.isNotBlank() },
            bold = info.bold,
            italic = info.italic,
            haloColor = info.haloColor,
            haloWidth = nonNegative(info.haloWidth),
            backgroundColor = info.backgroundColor,
            outlineColor = info.outlineColor,
            outlineWidth = nonNegative(info.outlineWidth),
            degradedFromRawJson = info.useRawJson,
        )
    }

    fun planAll(list: List<LabelInfo>): List<LabelSpec> = list.mapNotNull { plan(it) }

    /** 0–4 → LabelTextLayout；越界按 0（Automatic）。 */
    fun layout(value: Int): Int = LabelTextLayout.fromValue(value)?.value ?: 0

    /** 0–4 → LabelDeconflictionStrategy；越界按 1（Dynamic，也是缺键默认）。 */
    fun deconfliction(value: Int): Int = LabelDeconflictionStrategy.fromValue(value)?.value
        ?: LabelDeconflictionStrategy.DEFAULT_VALUE

    /** 字号小于 1 在 Esri 侧不可读，按 1 处理；上限 100 只为防手滑。 */
    fun fontSize(value: Double): Double = when {
        !value.isFinite() || value <= 0 -> 10.0
        value < 1.0 -> 1.0
        value > 100.0 -> 100.0
        else -> value
    }

    private fun nonNegative(value: Double): Double = if (value.isFinite() && value > 0) value else 0.0
}
