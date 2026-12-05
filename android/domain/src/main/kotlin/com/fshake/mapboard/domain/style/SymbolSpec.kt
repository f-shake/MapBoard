package com.fshake.mapboard.domain.style

import com.fshake.mapboard.contract.color.MbColor
import com.fshake.mapboard.contract.layers.LineMarkerPlacement

/**
 * 与 Esri 无关的符号规格：规划器产出它，`EsriStyleFactory` 照着造 Esri 对象。
 *
 * 为什么不让规划器直接造 Esri 符号：Esri 类型带原生库，JVM 单测里一碰就崩；
 * 把“决定画成什么”留在纯 Kotlin 里，41 个真实符号才能在桌面单测里跑完。
 */
sealed interface SymbolSpec {
    /** 点 / 多点。 */
    data class Marker(
        val style: Int,
        val color: MbColor,
        val size: Double,
        val outlineStyle: Int,
        val outlineColor: MbColor,
        val outlineWidth: Double,
    ) : SymbolSpec

    /** 线。箭头为 null 表示不加箭头。 */
    data class Line(
        val style: Int,
        val color: MbColor,
        val width: Double,
        val arrow: LineMarkerPlacement?,
    ) : SymbolSpec

    /** 面。 */
    data class Fill(
        val style: Int,
        val color: MbColor,
        val outlineStyle: Int,
        val outlineColor: MbColor,
        val outlineWidth: Double,
    ) : SymbolSpec
}
