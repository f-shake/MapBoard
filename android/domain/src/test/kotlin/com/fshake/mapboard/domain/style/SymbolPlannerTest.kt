package com.fshake.mapboard.domain.style

import com.fshake.mapboard.contract.color.MbColor
import com.fshake.mapboard.contract.layers.LineMarkerPlacement
import com.fshake.mapboard.contract.layers.SymbolInfo
import com.fshake.mapboard.domain.model.GeometryKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * 符号映射：每个几何类型用哪些字段、忽略哪些字段，以及越界值怎么退。
 */
class SymbolPlannerTest {

    private fun marker(spec: SymbolSpec) = spec as SymbolSpec.Marker
    private fun line(spec: SymbolSpec) = spec as SymbolSpec.Line
    private fun fill(spec: SymbolSpec) = spec as SymbolSpec.Fill

    @Test
    fun pointUsesFillColorSizeAndLineOutline() {
        val spec = marker(
            SymbolPlanner.plan(
                SymbolInfo(pointStyle = 3, fillColor = MbColor(0xFF0000FF.toInt()), size = 12.0,
                    lineStyle = 1, lineColor = MbColor(0xFF00FF00.toInt()), outlineWidth = 3.0),
                GeometryKind.POINT,
            ),
        )

        assertEquals(3, spec.style)
        assertEquals(MbColor(0xFF0000FF.toInt()), spec.color)
        assertEquals(12.0, spec.size, 0.0)
        assertEquals(1, spec.outlineStyle)
        assertEquals(MbColor(0xFF00FF00.toInt()), spec.outlineColor)
        assertEquals(3.0, spec.outlineWidth, 0.0)
    }

    @Test
    fun pointIgnoresFillStyleAndArrow() {
        val a = marker(SymbolPlanner.plan(SymbolInfo(fillStyle = 1, arrow = 2), GeometryKind.POINT))
        val b = marker(SymbolPlanner.plan(SymbolInfo(fillStyle = 6, arrow = 0), GeometryKind.POINT))

        assertEquals(a, b)
    }

    @Test
    fun lineUsesLineColorAndWidth() {
        val spec = line(
            SymbolPlanner.plan(
                SymbolInfo(lineStyle = 11, lineColor = MbColor(0xFF102030.toInt()), outlineWidth = 4.0),
                GeometryKind.LINE,
            ),
        )

        assertEquals(11, spec.style)
        assertEquals(MbColor(0xFF102030.toInt()), spec.color)
        assertEquals(4.0, spec.width, 0.0)
        assertEquals(null, spec.arrow)
    }

    @Test
    fun lineIgnoresFillColorAndSize() {
        val a = line(SymbolPlanner.plan(SymbolInfo(fillColor = MbColor.RED, size = 20.0), GeometryKind.LINE))
        val b = line(SymbolPlanner.plan(SymbolInfo(fillColor = MbColor.GREEN, size = 2.0), GeometryKind.LINE))

        assertEquals(a, b)
    }

    @Test
    fun arrowOneIsBegin() {
        assertEquals(
            LineMarkerPlacement.BEGIN,
            line(SymbolPlanner.plan(SymbolInfo(arrow = 1), GeometryKind.LINE)).arrow,
        )
    }

    @Test
    fun arrowTwoIsEnd() {
        assertEquals(
            LineMarkerPlacement.END,
            line(SymbolPlanner.plan(SymbolInfo(arrow = 2), GeometryKind.LINE)).arrow,
        )
    }

    @Test
    fun arrowAboveThreeFallsBackToBothEnds() {
        assertEquals(
            LineMarkerPlacement.BEGIN_AND_END,
            line(SymbolPlanner.plan(SymbolInfo(arrow = 4), GeometryKind.LINE)).arrow,
        )
    }

    @Test
    fun polygonUsesFillStyleColorAndOutline() {
        val spec = fill(
            SymbolPlanner.plan(
                SymbolInfo(fillStyle = 1, fillColor = MbColor(0x66008000), lineStyle = 0,
                    lineColor = MbColor.CORNSILK, outlineWidth = 1.5),
                GeometryKind.POLYGON,
            ),
        )

        assertEquals(1, spec.style)
        assertEquals(MbColor(0x66008000), spec.color)
        assertEquals(0, spec.outlineStyle)
        assertEquals(MbColor.CORNSILK, spec.outlineColor)
        assertEquals(1.5, spec.outlineWidth, 0.0)
    }

    @Test
    fun invalidFillStyleFallsBackToSolid() {
        assertEquals(6, fill(SymbolPlanner.plan(SymbolInfo(fillStyle = 99), GeometryKind.POLYGON)).style)
    }

    @Test
    fun invalidLineStyleFallsBackToSolid() {
        assertEquals(5, line(SymbolPlanner.plan(SymbolInfo(lineStyle = -3), GeometryKind.LINE)).style)
    }

    @Test
    fun invalidMarkerStyleFallsBackToCircle() {
        assertEquals(0, marker(SymbolPlanner.plan(SymbolInfo(pointStyle = 42), GeometryKind.POINT)).style)
    }

    @Test
    fun nullSymbolUsesDotNetPointDefault() {
        val spec = marker(SymbolPlanner.plan(null, GeometryKind.POINT))

        assertEquals(0, spec.style)
        assertEquals(6.0, spec.size, 0.0)
        assertEquals(MbColor(0xFFE36C09.toInt()), spec.color)
        assertEquals(MbColor(0xFFF2F2F2.toInt()), spec.outlineColor)
        assertEquals(1.0, spec.outlineWidth, 0.0)
    }

    @Test
    fun nullSymbolUsesDotNetLineDefault() {
        val spec = line(SymbolPlanner.plan(null, GeometryKind.LINE))

        assertEquals(5, spec.style)
        assertEquals(MbColor(0xBB12EDED.toInt()), spec.color)
        assertEquals(2.0, spec.width, 0.0)
    }

    @Test
    fun nullSymbolUsesDotNetPolygonDefault() {
        val spec = fill(SymbolPlanner.plan(null, GeometryKind.POLYGON))

        assertEquals(6, spec.style)
        assertEquals(MbColor(0x66008000), spec.color)
        assertEquals(MbColor(0xFF92CDDC.toInt()), spec.outlineColor)
        assertEquals(2.0, spec.outlineWidth, 0.0)
    }

    @Test
    fun nonPositiveSizeFallsBackToSix() {
        assertEquals(6.0, marker(SymbolPlanner.plan(SymbolInfo(size = 0.0), GeometryKind.POINT)).size, 0.0)
        assertEquals(6.0, marker(SymbolPlanner.plan(SymbolInfo(size = -2.0), GeometryKind.POINT)).size, 0.0)
    }

    @Test
    fun nonFiniteSizeFallsBackToDefaults() {
        // NaN / Infinity 会一路传到 Esri 的符号尺寸里，必须在规划层挡掉
        assertEquals(6.0, marker(SymbolPlanner.plan(SymbolInfo(size = Double.NaN), GeometryKind.POINT)).size, 0.0)
        assertEquals(
            6.0,
            marker(SymbolPlanner.plan(SymbolInfo(size = Double.POSITIVE_INFINITY), GeometryKind.POINT)).size,
            0.0,
        )
        assertEquals(6.0, marker(SymbolPlanner.plan(SymbolInfo(size = Double.NEGATIVE_INFINITY), GeometryKind.POINT)).size, 0.0)
        assertEquals(1.0, line(SymbolPlanner.plan(SymbolInfo(outlineWidth = Double.NaN), GeometryKind.LINE)).width, 0.0)
        assertEquals(0.0, marker(SymbolPlanner.plan(SymbolInfo(outlineWidth = Double.NaN), GeometryKind.POINT)).outlineWidth, 0.0)
    }
}
