package com.fshake.mapboard.ui.track

import com.fshake.mapboard.domain.track.ProfileAxis
import com.fshake.mapboard.domain.track.ProfileSample
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 图表几何：刻度、值域映射、游标下标、气压换算。
 *
 * 这些都是“错了也画得出来”的换算——最小值没落在底边、游标指到隔壁那颗点，
 * 肉眼只会觉得“有点怪”，所以必须靠断言。
 */
class ChartMathTest {

    private fun sample(index: Int, distance: Double, elapsed: Long) = ProfileSample(
        sourceIndex = index,
        distanceMeters = distance,
        elapsedMillis = elapsed,
        speedMps = 2.0,
        altitudeMeters = 100.0,
        pressureRelativeMeters = null,
        breaksBefore = false,
    )

    private fun mantissaOf(step: Double): Double = step / 10.0.pow(floor(log10(step)))

    @Test
    fun cursorLookupFollowsAxisValuesNotSampleCount() {
        // 点距刻意不均：0、800、850、1000 米。f=0.5 落在 500 米处——
        // 按轴值应取最近的 800（下标 1），按“下标比例”会取 round(0.5×3)=3 个间隔后的下标 2。
        // 两者答案不同，所以这条断言能真正区分实现方式。
        val samples = listOf(
            sample(0, 0.0, 0L),
            sample(1, 800.0, 1000L),
            sample(2, 850.0, 2000L),
            sample(3, 1000.0, 3000L),
        )
        val ticks = ChartMath.axisTicks(samples, ProfileAxis.DISTANCE)

        assertEquals(
            1,
            ChartMath.sampleIndexAtFraction(0.5f, samples, ProfileAxis.DISTANCE, ticks),
            "应按轴值取 800 米那颗，而不是按下标比例取第 3 颗",
        )
        // f=1 必须落在最后一个样本上（上界若被取整到比末值大，也不能越界）
        assertEquals(
            samples.lastIndex,
            ChartMath.sampleIndexAtFraction(1f, samples, ProfileAxis.DISTANCE, ticks),
        )
    }

    @Test
    fun axisTicksUpperBoundMayExceedLastSample() {
        val samples = listOf(sample(0, 0.0, 0L), sample(1, 1523.0, 1000L))
        val ticks = ChartMath.axisTicks(samples, ProfileAxis.DISTANCE)

        assertTrue(ticks.max >= 1523.0, "上界要盖住末值")
        // 上界被取整到 2000 时，f=1 的游标线落在 2000，查样本仍应落在最后一个点
        assertEquals(1, ChartMath.sampleIndexAtFraction(1f, samples, ProfileAxis.DISTANCE, ticks))
    }

    @Test
    fun ticksUseNiceSteps() {
        val scale = ChartMath.ticks(0.0, 92.1, 4)
        val step = scale.ticks[1] - scale.ticks[0]
        val mantissa = mantissaOf(step)

        assertTrue(
            abs(mantissa - 1.0) < 1e-9 || abs(mantissa - 2.0) < 1e-9 || abs(mantissa - 5.0) < 1e-9,
            "刻度步长必须是 1/2/5×10^k，实际 $step",
        )
        assertTrue(scale.ticks.size in 2..8, "刻度数量要克制，实际 ${scale.ticks.size}")
    }

    @Test
    fun ticksCoverTheWholeRange() {
        val scale = ChartMath.ticks(3.7, 92.1, 4)

        assertTrue(scale.min <= 3.7, "下界没盖住数据，实际 ${scale.min}")
        assertTrue(scale.max >= 92.1, "上界没盖住数据，实际 ${scale.max}")
        assertTrue(scale.ticks.first() <= 3.7)
        assertTrue(scale.ticks.last() >= 92.1)
    }

    @Test
    fun ticksAreEvenlySpaced() {
        val scale = ChartMath.ticks(0.0, 1234.0, 4)
        val steps = scale.ticks.zipWithNext { a, b -> b - a }

        assertTrue(steps.isNotEmpty())
        assertTrue(steps.all { abs(it - steps.first()) < 1e-6 }, "刻度间距必须一致，实际 $steps")
    }

    @Test
    fun flatSeriesStillGetsAnAxis() {
        val scale = ChartMath.ticks(100.0, 100.0, 4)

        assertTrue(scale.max > scale.min, "常数序列也要给上下留白，否则曲线压在边框上")
        assertTrue(scale.ticks.size >= 2)
    }

    @Test
    fun invertedAndNonFiniteRangesDoNotCrash() {
        val inverted = ChartMath.ticks(10.0, 0.0, 4)
        val broken = ChartMath.ticks(Double.NaN, Double.NaN, 4)

        assertTrue(inverted.max >= inverted.min)
        assertTrue(broken.max > broken.min)
        assertTrue(broken.ticks.size >= 2)
    }

    @Test
    fun timeTicksUseClockFriendlySteps() {
        // 77 分钟的一条轨迹：步长要落在整分钟上，不能是 33 分 20 秒
        val scale = ChartMath.timeTicks(0L, 4_620_000L, 4)

        assertEquals(1_800_000.0, scale.ticks[1] - scale.ticks[0], 1e-6)
        assertTrue(scale.max >= 4_620_000L)
        assertTrue(scale.ticks.all { it % 1_800_000.0 == 0.0 })
    }

    @Test
    fun shortTimeTicksStayInSeconds() {
        val scale = ChartMath.timeTicks(0L, 90_000L, 4)

        assertEquals(30_000.0, scale.ticks[1] - scale.ticks[0], 1e-6)
        assertEquals(4, scale.ticks.size)
    }

    @Test
    fun axisValueFollowsAxis() {
        val point = sample(index = 0, distance = 1234.0, elapsed = 600_000L)

        assertEquals(1234.0, ChartMath.axisValue(point, ProfileAxis.DISTANCE), 1e-9)
        assertEquals(600_000.0, ChartMath.axisValue(point, ProfileAxis.TIME), 1e-9)
    }

    @Test
    fun valueFractionPutsEndsOnTheEdges() {
        assertEquals(0f, ChartMath.valueFraction(3.0, 3.0, 9.0), 1e-6f)
        assertEquals(1f, ChartMath.valueFraction(9.0, 3.0, 9.0), 1e-6f)
        assertEquals(0.5f, ChartMath.valueFraction(6.0, 3.0, 9.0), 1e-6f)
        assertEquals(0f, ChartMath.valueFraction(-100.0, 3.0, 9.0), 1e-6f, "越界要被钳住")
        assertEquals(1f, ChartMath.valueFraction(100.0, 3.0, 9.0), 1e-6f)
    }

    @Test
    fun valueFractionIsHalfForFlatRange() {
        assertEquals(0.5f, ChartMath.valueFraction(5.0, 5.0, 5.0), 1e-6f)
    }

    @Test
    fun barometricAltitudeAnchorsOnGpsReference() {
        assertEquals(112.5, ChartMath.barometricAltitude(100.0, 12.5)!!, 1e-9)
        assertEquals(0.0, ChartMath.barometricAltitude(null, 0.0)!!, 1e-9)
        assertEquals(12.5, ChartMath.barometricAltitude(null, 12.5)!!, 1e-9)
        assertNull(ChartMath.barometricAltitude(100.0, null), "没有气压读数就没有那条线")
    }

    @Test
    fun chartScaleIsUsableForAFullTrack() {
        val scale = ChartMath.ticks(0.0, 302.4, 4)

        assertNotNull(scale.ticks)
        assertTrue(scale.max >= 302.4)
        assertTrue(scale.min <= 0.0)
    }
}
