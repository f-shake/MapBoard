package com.fshake.mapboard.domain.tiles

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 比例尺文案：整数值、米/千米切换、无效输入给空。
 */
class ScaleTextTest {

    @Test
    fun ratioUsesThousandsSeparator() {
        assertEquals("1:50,000", ScaleText.ratio(50000.0))
        assertEquals("1:1,000,000", ScaleText.ratio(1_000_000.0))
    }

    @Test
    fun smallRatioKeepsDecimals() {
        assertEquals("1:2.50", ScaleText.ratio(2.5))
        assertEquals("", ScaleText.ratio(0.0))
        assertEquals("", ScaleText.ratio(Double.NaN))
    }

    @Test
    fun distanceSwitchesAtOneKilometer() {
        assertEquals("80 m", ScaleText.distance(80.0))
        assertEquals("1 km", ScaleText.distance(1000.0))
        assertEquals("2 km", ScaleText.distance(2000.0))
        assertEquals("0.5 m", ScaleText.distance(0.5))
        assertEquals("", ScaleText.distance(0.0))
    }

    @Test
    fun barPicksNiceNumberWithinTarget() {
        // 每 dp 2 米、目标 72dp → 144 米，取不超过它的“整”数 100 米 → 50dp
        val spec = ScaleText.bar(unitsPerDip = 2.0, targetWidthDp = 72f)

        assertEquals("100 m", spec.label)
        assertEquals(50f, spec.widthDp, 0.01f)
    }

    @Test
    fun barWithoutUnitsPerDipIsEmpty() {
        assertEquals(ScaleBarSpec(0f, ""), ScaleText.bar(0.0))
        assertEquals(ScaleBarSpec(0f, ""), ScaleText.bar(Double.NaN))
    }

    @Test
    fun niceNumberBoundaries() {
        assertEquals(5.0, ScaleText.niceNumber(9.9), 1e-9)
        assertEquals(2.0, ScaleText.niceNumber(4.9), 1e-9)
        assertEquals(1.0, ScaleText.niceNumber(1.5), 1e-9)
        assertTrue(ScaleText.niceNumber(0.0) == 0.0)
    }
}
