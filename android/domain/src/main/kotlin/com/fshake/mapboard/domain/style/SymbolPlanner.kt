package com.fshake.mapboard.domain.style

import com.fshake.mapboard.contract.color.MbColor
import com.fshake.mapboard.contract.layers.LineMarkerPlacement
import com.fshake.mapboard.contract.layers.StyleEnums
import com.fshake.mapboard.contract.layers.SymbolInfo
import com.fshake.mapboard.domain.model.GeometryKind

/**
 * `SymbolInfo`（整数样式 + 颜色 + 尺寸）到 [SymbolSpec] 的翻译。
 *
 * 规则照 `MapBoard.Core/Util/StyleUtility.cs` 的 `ToSymbol`：
 * 点用 pointStyle/fillColor/size + 外框，线用 lineStyle/lineColor/outlineWidth（arrow>0 才加箭头），
 * 面用 fillStyle/fillColor + 外框。**没有缺省符号时用 .NET 的三套内置默认**（见 [defaultFor]），
 * 而不是把 SymbolInfo 的字段默认值直接套上去——那会得到绿面红边的怪符号。
 */
object SymbolPlanner {

    fun plan(info: SymbolInfo?, kind: GeometryKind): SymbolSpec {
        if (info == null) {
            return defaultFor(kind)
        }
        return when (kind) {
            GeometryKind.POINT -> SymbolSpec.Marker(
                style = markerStyle(info.pointStyle),
                color = info.fillColor,
                size = positiveOr(info.size, 6.0),
                outlineStyle = lineStyle(info.lineStyle),
                outlineColor = info.lineColor,
                outlineWidth = nonNegative(info.outlineWidth),
            )

            GeometryKind.LINE -> SymbolSpec.Line(
                style = lineStyle(info.lineStyle),
                color = info.lineColor,
                width = positiveOr(info.outlineWidth, 1.0),
                arrow = LineMarkerPlacement.fromArrowValue(info.arrow),
            )

            GeometryKind.POLYGON -> SymbolSpec.Fill(
                style = fillStyle(info.fillStyle),
                color = info.fillColor,
                outlineStyle = lineStyle(info.lineStyle),
                outlineColor = info.lineColor,
                outlineWidth = nonNegative(info.outlineWidth),
            )

            // 无几何的图层不会被渲染；给个点符号只为让函数总可调用
            GeometryKind.UNKNOWN -> defaultFor(kind)
        }
    }

    /**
     * .NET 的三套内置默认符号（`SymbolInfo.DefaultPointSymbol` 等）。
     * 颜色值直接照抄，改颜色等于改观感，别顺手动。
     */
    fun defaultFor(kind: GeometryKind): SymbolSpec = when (kind) {
        GeometryKind.POINT, GeometryKind.UNKNOWN -> SymbolSpec.Marker(
            style = 0,
            color = MbColor(0xFFE36C09.toInt()),
            size = 6.0,
            outlineStyle = 5,
            outlineColor = MbColor(0xFFF2F2F2.toInt()),
            outlineWidth = 1.0,
        )

        GeometryKind.LINE -> SymbolSpec.Line(
            style = 5,
            color = MbColor(0xBB12EDED.toInt()),
            width = 2.0,
            arrow = null,
        )

        GeometryKind.POLYGON -> SymbolSpec.Fill(
            style = 6,
            color = MbColor(0x66008000),
            outlineStyle = 5,
            outlineColor = MbColor(0xFF92CDDC.toInt()),
            outlineWidth = 2.0,
        )
    }

    /** 越界的样式整数退回默认，不让坏数据把整层图崩掉。 */
    fun fillStyle(value: Int): Int = if (StyleEnums.fillStyleName(value) != null) value else 6

    fun lineStyle(value: Int): Int = if (StyleEnums.lineStyleName(value) != null) value else 5

    fun markerStyle(value: Int): Int = if (StyleEnums.markerStyleName(value) != null) value else 0

    private fun positiveOr(value: Double, fallback: Double): Double =
        if (value.isFinite() && value > 0) value else fallback

    private fun nonNegative(value: Double): Double =
        if (value.isFinite() && value > 0) value else 0.0
}
