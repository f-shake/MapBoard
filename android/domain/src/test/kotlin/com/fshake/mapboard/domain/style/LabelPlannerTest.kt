package com.fshake.mapboard.domain.style

import com.fshake.mapboard.contract.color.MbColor
import com.fshake.mapboard.contract.layers.LabelInfo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 标注规划：`UseRawJson` 的两条分支、按键构造的 18 个键、越界值钳制、空表达式跳过。
 */
class LabelPlannerTest {

    private val full = LabelInfo(
        allowOverlap = true,
        allowRepeat = true,
        backgroundColor = MbColor(0x80FFFFFF.toInt()),
        bold = true,
        deconflictionStrategy = 2,
        expression = "IIf(\$feature.Date > 0, \$feature.Name, \"\")",
        fontColor = MbColor.RED,
        fontFamily = "sans-serif",
        fontSize = 12.0,
        haloColor = MbColor.CORNSILK,
        haloWidth = 2.0,
        italic = true,
        layout = 4,
        minScale = 5000.0,
        outlineColor = MbColor.BLACK,
        outlineWidth = 1.0,
        repeatDistance = 250,
        whereClause = "Status = '正常'",
    )

    private fun fieldsOf(info: LabelInfo): LabelSpec.Fields = LabelPlanner.plan(info) as LabelSpec.Fields

    @Test
    fun blankExpressionIsSkipped() {
        assertNull(LabelPlanner.plan(LabelInfo(expression = null)))
        assertNull(LabelPlanner.plan(LabelInfo(expression = "   ")))
    }

    @Test
    fun allFieldsAreMapped() {
        val spec = fieldsOf(full)

        assertEquals(full.expression, spec.expression)
        assertEquals("Status = '正常'", spec.whereClause)
        assertEquals(5000.0, spec.minScale)
        assertEquals(4, spec.layout)
        assertEquals(2, spec.deconfliction)
        assertEquals(250.0, spec.repeatDistance, 0.0)
        assertTrue(spec.allowRepeat)
        assertTrue(spec.allowOverlap)
        assertEquals(MbColor.RED, spec.fontColor)
        assertEquals(12.0, spec.fontSize, 0.0)
        assertEquals("sans-serif", spec.fontFamily)
        assertTrue(spec.bold)
        assertTrue(spec.italic)
        assertEquals(MbColor.CORNSILK, spec.haloColor)
        assertEquals(2.0, spec.haloWidth, 0.0)
        assertEquals(MbColor(0x80FFFFFF.toInt()), spec.backgroundColor)
        assertEquals(MbColor.BLACK, spec.outlineColor)
        assertEquals(1.0, spec.outlineWidth, 0.0)
        // 没声明 UseRawJson，不该带“退化”标记
        assertFalse(spec.degradedFromRawJson)
    }

    @Test
    fun rawJsonTakesPrecedenceOverExpression() {
        val json = """{"labelExpressionInfo":{"expression":"${'$'}feature.Name"}}"""

        val spec = LabelPlanner.plan(
            LabelInfo(expression = "忽略我", useRawJson = true, rawJson = json),
        )

        assertTrue(spec is LabelSpec.RawJson)
        assertEquals(json, (spec as LabelSpec.RawJson).json)
    }

    @Test
    fun rawJsonIsTrimmed() {
        val spec = LabelPlanner.plan(
            LabelInfo(expression = "x", useRawJson = true, rawJson = "  {}  "),
        )

        assertEquals("{}", (spec as LabelSpec.RawJson).json)
    }

    @Test
    fun useRawJsonWithoutJsonDegradesWithFlag() {
        // 声明走 JSON 却拿不到 JSON：退化为按键构造，并标记出来让 :data 记警告
        val spec = fieldsOf(LabelInfo(expression = "x", useRawJson = true, rawJson = "   "))

        assertTrue(spec.degradedFromRawJson)
        assertEquals("x", spec.expression)
    }

    @Test
    fun useRawJsonWithoutExpressionAndWithoutJsonIsSkipped() {
        assertNull(LabelPlanner.plan(LabelInfo(expression = null, useRawJson = true, rawJson = null)))
    }

    @Test
    fun zeroMinScaleMeansNoLimit() {
        assertNull(fieldsOf(LabelInfo(expression = "x", minScale = 0.0)).minScale)
    }

    @Test
    fun negativeMinScaleMeansNoLimit() {
        assertNull(fieldsOf(LabelInfo(expression = "x", minScale = -100.0)).minScale)
    }

    @Test
    fun invalidLayoutFallsBackToAutomatic() {
        assertEquals(0, fieldsOf(LabelInfo(expression = "x", layout = 9)).layout)
    }

    @Test
    fun validDeconflictionIsKept() {
        assertEquals(4, fieldsOf(LabelInfo(expression = "x", deconflictionStrategy = 4)).deconfliction)
    }

    @Test
    fun invalidDeconflictionFallsBackToDynamic() {
        assertEquals(1, fieldsOf(LabelInfo(expression = "x", deconflictionStrategy = 7)).deconfliction)
    }

    @Test
    fun nonPositiveFontSizeFallsBackToTen() {
        assertEquals(10.0, fieldsOf(LabelInfo(expression = "x", fontSize = 0.0)).fontSize, 0.0)
    }

    @Test
    fun oversizedFontSizeIsClamped() {
        assertEquals(100.0, fieldsOf(LabelInfo(expression = "x", fontSize = 500.0)).fontSize, 0.0)
    }

    @Test
    fun blankFontFamilyMeansSystemFont() {
        assertNull(fieldsOf(LabelInfo(expression = "x", fontFamily = "  ")).fontFamily)
    }

    @Test
    fun multilineArcadeIsPreserved() {
        val expression = "IIf(\r\n    year(\$feature.Date) > 0,\r\n    text(1),\r\n    \"\"\r\n)"

        assertEquals(expression, fieldsOf(LabelInfo(expression = expression)).expression)
    }

    @Test
    fun planAllSkipsBlankButKeepsOrder() {
        val specs = LabelPlanner.planAll(
            listOf(
                LabelInfo(expression = "a"),
                LabelInfo(expression = ""),
                LabelInfo(expression = "b"),
            ),
        )

        assertEquals(listOf("a", "b"), specs.map { (it as LabelSpec.Fields).expression })
    }
}
