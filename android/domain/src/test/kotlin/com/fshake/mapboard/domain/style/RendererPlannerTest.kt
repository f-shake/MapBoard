package com.fshake.mapboard.domain.style

import com.fshake.mapboard.contract.color.MbColor
import com.fshake.mapboard.contract.layers.FieldInfo
import com.fshake.mapboard.contract.layers.SymbolInfo
import com.fshake.mapboard.contract.layers.UniqueValueRendererInfo
import com.fshake.mapboard.domain.model.GeometryKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 唯一值渲染器：raw JSON 优先、多字段拆分、按字段类型转换、异常键丢弃。
 */
class RendererPlannerTest {

    private val fields = listOf(
        FieldInfo(name = "Status", type = 3),
        FieldInfo(name = "TypeID", type = 0),
        FieldInfo(name = "GHZT", type = 0),
    )

    private val symbol = SymbolInfo(pointStyle = 2, fillColor = MbColor.RED)

    @Test
    fun rawJsonWinsOverEverything() {
        val plan = RendererPlanner.plan(
            UniqueValueRendererInfo(
                useRawJson = true,
                rawJson = """{"type":"simple"}""",
                keyFieldName = "Status",
                symbols = mapOf("a" to symbol),
            ),
            fields,
            GeometryKind.POINT,
        )

        assertEquals(RendererPlan.RawJson("""{"type":"simple"}"""), plan)
    }

    @Test
    fun rawJsonIgnoredWhenFlagOff() {
        val plan = RendererPlanner.plan(
            UniqueValueRendererInfo(useRawJson = false, rawJson = "{bad}", keyFieldName = "Status", symbols = mapOf("a" to symbol)),
            fields,
            GeometryKind.POINT,
        )

        assertTrue(plan is RendererPlan.UniqueValues)
    }

    @Test
    fun blankRawJsonFallsThrough() {
        val plan = RendererPlanner.plan(
            UniqueValueRendererInfo(useRawJson = true, rawJson = "  ", keyFieldName = "Status", symbols = mapOf("a" to symbol)),
            fields,
            GeometryKind.POINT,
        )

        assertTrue(plan is RendererPlan.UniqueValues)
    }

    @Test
    fun singleFieldProducesOneEntry() {
        val plan = RendererPlanner.plan(
            UniqueValueRendererInfo(keyFieldName = "Status", symbols = mapOf("正常" to symbol)),
            fields,
            GeometryKind.POINT,
        ) as RendererPlan.UniqueValues

        assertEquals(listOf("Status"), plan.fieldNames)
        assertEquals(listOf("正常"), plan.entries.single().values)
        assertEquals("正常", plan.entries.single().label)
    }

    @Test
    fun multiFieldSplitsOnPipe() {
        val plan = RendererPlanner.plan(
            UniqueValueRendererInfo(keyFieldName = "TypeID|GHZT", symbols = mapOf("120201|10" to symbol)),
            fields,
            GeometryKind.POINT,
        ) as RendererPlan.UniqueValues

        assertEquals(listOf("TypeID", "GHZT"), plan.fieldNames)
        assertEquals(listOf<Any>(120201, 10), plan.entries.single().values)
    }

    @Test
    fun emptyMarkerAndChineseEmptyNormalize() {
        val plan = RendererPlanner.plan(
            UniqueValueRendererInfo(keyFieldName = "Status", symbols = mapOf("" to symbol, "（空）" to symbol)),
            fields,
            GeometryKind.POINT,
        ) as RendererPlan.UniqueValues

        assertEquals(listOf("", ""), plan.entries.map { it.values.single() })
        assertEquals(listOf("", "（空）"), plan.entries.map { it.label })
    }

    @Test
    fun integerFieldValuesAreConverted() {
        val plan = RendererPlanner.plan(
            UniqueValueRendererInfo(keyFieldName = "TypeID", symbols = mapOf("120201" to symbol)),
            fields,
            GeometryKind.LINE,
        ) as RendererPlan.UniqueValues

        assertEquals(listOf<Any>(120201), plan.entries.single().values)
    }

    @Test
    fun symbolsWithoutKeyFieldFallBackToDefault() {
        val plan = RendererPlanner.plan(
            UniqueValueRendererInfo(keyFieldName = null, symbols = emptyMap(), defaultSymbol = symbol),
            fields,
            GeometryKind.POINT,
        ) as RendererPlan.DefaultOnly

        assertTrue(plan.symbol is SymbolSpec.Marker)
    }

    @Test
    fun defaultSymbolIsUsedWhenProvided() {
        val plan = RendererPlanner.plan(
            UniqueValueRendererInfo(defaultSymbol = symbol, keyFieldName = "Status", symbols = mapOf("a" to symbol)),
            fields,
            GeometryKind.POINT,
        ) as RendererPlan.UniqueValues

        assertEquals(SymbolPlanner.plan(symbol, GeometryKind.POINT), plan.defaultSymbol)
    }

    @Test
    fun mismatchedKeyPartsAreSkipped() {
        val plan = RendererPlanner.plan(
            UniqueValueRendererInfo(keyFieldName = "TypeID|GHZT", symbols = mapOf("120201" to symbol)),
            fields,
            GeometryKind.POINT,
        )

        assertTrue(plan is RendererPlan.DefaultOnly)
    }

    @Test
    fun unknownFieldFallsBackToTextMatching() {
        val plan = RendererPlanner.plan(
            UniqueValueRendererInfo(keyFieldName = "NotInSnapshot", symbols = mapOf("120201" to symbol)),
            fields,
            GeometryKind.POINT,
        ) as RendererPlan.UniqueValues

        // 字段不在快照里时按 TEXT 处理：值原样保留，而不是整条被丢掉
        assertEquals(listOf<Any>("120201"), plan.entries.single().values)
    }

    @Test
    fun nonNumericValueForIntegerFieldIsSkipped() {
        val plan = RendererPlanner.plan(
            UniqueValueRendererInfo(keyFieldName = "TypeID", symbols = mapOf("甲" to symbol)),
            fields,
            GeometryKind.POINT,
        )

        assertTrue(plan is RendererPlan.DefaultOnly)
    }
}
