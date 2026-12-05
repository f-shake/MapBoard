package com.fshake.mapboard.domain.track

import com.fshake.mapboard.domain.model.SpeedScale
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 速度色带：分位归一化、静止排除、退化兜底、色级与配色端点。
 */
class TrackColorScaleTest {

    private val scale = TrackColorScale()

    private fun speeds(range: ClosedFloatingPointRange<Double>, count: Int): List<Double> =
        (0 until count).map { index ->
            if (count == 1) range.start else range.start + (range.endInclusive - range.start) * index / (count - 1)
        }

    @Test
    fun warmupUsesWideRangeSoFirstMinuteDoesNotFlicker() {
        val result = scale.scale(listOf(3.0, 3.5, 4.0, 4.5, 5.0))

        assertEquals(0.0, result.minKmh, 0.001)
        assertEquals(10.0, result.maxKmh, 0.001)
    }

    @Test
    fun percentilesTrimOutliers() {
        val values = speeds(4.0..6.0, 99) + listOf(50.0)

        val result = scale.scale(values)

        assertTrue(result.maxKmh < 10.0, "一个 50 km/h 的跳点不该把色带拉到 50")
        assertTrue(result.minKmh >= 3.9)
    }

    @Test
    fun stationarySamplesDoNotShrinkTheScale() {
        val values = List(10) { 0.1 } + speeds(4.0..6.0, 35)

        val result = scale.scale(values)

        assertTrue(result.minKmh >= 3.9, "静止点不参与分位，否则色带会被压到 0")
        assertTrue(result.maxKmh <= 6.1)
    }

    @Test
    fun allStationaryReturnsDegenerateRangeSoNothingTurnsRed() {
        val result = scale.scale(List(20) { 0.1 })

        // 退化区间（两端同为 0）而不是 0–1 km/h：后者会把起步后的第一颗点压到最快档
        assertEquals(0.0, result.minKmh, 0.001)
        assertEquals(0.0, result.maxKmh, 0.001)
        assertEquals(0, scale.level(1.2, result), "静止后起步的点不该被染成最快端")
        assertEquals(0, scale.level(0.0, result))
    }

    @Test
    fun levelUsesTheBucketCountCarriedByTheScale() {
        // 调用方可能拿着“归并成 8 档”的色带回来取色：档位必须跟着 scale 走，不能越界
        val merged = SpeedScale(minKmh = 0.0, maxKmh = 40.0, levels = 8)

        assertEquals(0, scale.level(0.5, merged))
        assertEquals(7, scale.level(40.0, merged))
        assertEquals(7, scale.level(80.0, merged), "超过上限也夹在最后一档")
    }

    @Test
    fun equalSpeedStillGetsAOneKmhWindow() {
        val result = scale.scale(List(40) { 5.0 })

        assertEquals(1.0, result.maxKmh - result.minKmh, 0.001)
    }

    @Test
    fun levelMapsEndpointsToFirstAndLastBucket() {
        val fixed = SpeedScale(minKmh = 0.0, maxKmh = 10.0, levels = 32)

        assertEquals(0, scale.level(0.2, fixed))
        assertEquals(31, scale.level(10.0, fixed))
        assertEquals(0, scale.level(-3.0, fixed))
        assertEquals(16, scale.level(5.0, fixed))
    }

    @Test
    fun levelTreatsStationaryAsSlowest() {
        val fixed = SpeedScale(minKmh = 4.0, maxKmh = 10.0, levels = 32)

        assertEquals(0, scale.level(0.1, fixed))
        assertEquals(31, scale.level(99.0, fixed))
    }

    @Test
    fun paletteEndpointsMatchLegacySpeedColours() {
        assertEquals(0xFF54A5F6.toInt(), TrackPalette.colorAt(0.0))
        assertEquals(0xFFFFB300.toInt(), TrackPalette.colorAt(0.5))
        assertEquals(0xFFFF0000.toInt(), TrackPalette.colorAt(1.0))
    }

    @Test
    fun legendColoursSpanTheRamp() {
        val colours = scale.legendColors(6)

        assertEquals(6, colours.size)
        assertTrue(colours.first() != colours.last())
        assertEquals(TrackPalette.colorAt(1.0 / 12), colours.first())
    }
}
