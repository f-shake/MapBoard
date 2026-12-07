package com.fshake.mapboard.domain.track

import com.fshake.mapboard.domain.model.TrackPoint
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 剖面构建：里程、速度回退与平滑、海拔去尖刺、断点、退化轴。
 *
 * 这些口径没有一条能靠看图验出来——平滑窗口差一格、断点处多磨一下，图上都只是“看着还行”。
 */
class TrackProfileTest {

    private val start: Instant = Instant.parse("2026-12-05T06:00:00Z")

    private fun point(
        seq: Int,
        index: Int,
        altitude: Double? = 100.0,
        speedMps: Double? = 2.8,
        skipDistance: Boolean = false,
        startsSegment: Boolean = false,
        pressure: Double? = null,
        seconds: Long = index * 2L,
        latitude: Double = 29.8000 + index * 0.00018,
        longitude: Double = 121.5500,
    ) = TrackPoint(
        seq = seq,
        // 默认每点向北 20 米左右，横坐标不变：里程只由纬度差决定，断言好算
        latitude = latitude,
        longitude = longitude,
        altitudeMeters = altitude,
        accuracyMeters = 4f,
        speedMps = speedMps,
        timeUtc = start.plusSeconds(seconds),
        startsSegment = startsSegment,
        skipDistance = skipDistance,
        pressureDeltaMeters = pressure,
    )

    private fun line(count: Int, altitude: (Int) -> Double? = { 100.0 }): List<TrackPoint> =
        (0 until count).map { index ->
            point(seq = index + 1, index = index, altitude = altitude(index))
        }

    @Test
    fun distanceSkipsFlaggedPoints() {
        val points = listOf(
            point(1, 0),
            point(2, 1),
            point(3, 2, skipDistance = true),
            point(4, 3),
        )

        val expected = TrackMath.cumulativeDistances(points).last()
        val profile = TrackProfileBuilder().build(points)!!

        assertEquals(expected, profile.totalMeters, 1e-6)
        // 被跳过的那一颗里程不涨，横坐标是平的
        assertEquals(profile.samples[1].distanceMeters, profile.samples[2].distanceMeters, 1e-9)
    }

    @Test
    fun speedFallsBackToDisplacementWhenChipReportsNothing() {
        val points = (0 until 5).map { point(seq = it + 1, index = it, speedMps = null) }

        val profile = TrackProfileBuilder().build(points)!!

        // 每点约 20 米 / 2 秒 ≈ 10 m/s
        val speed = profile.samples[4].speedMps!!
        assertTrue(speed in 8.0..12.0, "按位移补算的速度应在 10 m/s 附近，实际 $speed")
        assertNull(profile.samples[0].speedMps, "首点没有上一点，补不出速度就该是空值")
    }

    @Test
    fun unknownSpeedStaysNullInsteadOfZero() {
        // 芯片不报、又是分段起点（不能拿跨段位移算速度）：这颗点必须留空，
        // 不能落成 0 km/h —— 否则图上会在那里贴一条底边的假线
        val points = listOf(
            point(1, 0),
            point(2, 1, speedMps = null, skipDistance = true, startsSegment = true),
            point(3, 2, speedMps = null),
        )

        val profile = TrackProfileBuilder().build(points)!!

        assertNull(profile.samples[1].speedMps)
        assertNotNull(profile.samples[2].speedMps)
    }

    @Test
    fun smoothsSpeedWithThreePointWindow() {
        val points = listOf(
            point(1, 0, speedMps = 0.0),
            point(2, 1, speedMps = 9.0),
            point(3, 2, speedMps = 0.0),
            point(4, 3, speedMps = 9.0),
        )

        val profile = TrackProfileBuilder().build(points)!!

        // 3 点滑动均值（窗口是“含当前点的最近三个”）：0、4.5、3、6
        assertEquals(0.0, profile.samples[0].speedMps!!, 1e-9)
        assertEquals(4.5, profile.samples[1].speedMps!!, 1e-9)
        assertEquals(3.0, profile.samples[2].speedMps!!, 1e-9)
        assertEquals(6.0, profile.samples[3].speedMps!!, 1e-9)
    }

    @Test
    fun altitudeSpikeIsFlattenedByMedianWindow() {
        val points = line(21) { index -> if (index == 10) 200.0 else 100.0 }

        val profile = TrackProfileBuilder().build(points)!!

        // 孤立尖刺被中值窗口吃掉，显示值回到 100；均值窗口不会先把尖刺摊开
        assertEquals(100.0, profile.samples[10].altitudeMeters!!, 1e-6)
    }

    @Test
    fun altitudeGapIsInterpolatedBetweenNeighbours() {
        // 缺一颗的海拔填回来，而且要填在正确的趋势上：把洞开在一段均匀爬升中间，
        // 中值滤波不会把它抹掉，断言才能证明“插值本身”有效
        val points = line(21) { index -> if (index == 10) null else 100.0 + index }

        val profile = TrackProfileBuilder().build(points)!!

        assertEquals(110.0, profile.samples[10].altitudeMeters!!, 1e-6)
    }

    @Test
    fun altitudeSmoothingDoesNotCrossSegmentBoundary() {
        // 第二段整体高出 100 米：平滑窗口若跨过接缝，接缝附近会被磨成一段缓坡
        val points = (0 until 12).map { index ->
            point(
                seq = index + 1,
                index = index,
                altitude = if (index < 6) 100.0 else 200.0,
                startsSegment = index == 6,
                skipDistance = index == 6,
            )
        }

        val profile = TrackProfileBuilder().build(points)!!

        assertEquals(100.0, profile.samples[5].altitudeMeters!!, 1e-6)
        assertEquals(200.0, profile.samples[6].altitudeMeters!!, 1e-6)
    }

    @Test
    fun segmentStartIsMarkedAsBreak() {
        val points = (0 until 6).map { index ->
            point(seq = index + 1, index = index, startsSegment = index == 3, skipDistance = index == 3)
        }

        val profile = TrackProfileBuilder().build(points)!!

        assertFalse(profile.samples[2].breaksBefore)
        assertTrue(profile.samples[3].breaksBefore)
        assertEquals(1, profile.samples.count { it.breaksBefore })
    }

    @Test
    fun pressurePresenceIsCoveredByAnySample() {
        val withPressure = (0 until 5).map { index ->
            point(seq = index + 1, index = index, pressure = if (index >= 2) -1.5 else null)
        }

        assertTrue(TrackProfileBuilder().build(withPressure)!!.hasPressure)

        val without = (0 until 5).map { point(seq = it + 1, index = it) }
        assertFalse(TrackProfileBuilder().build(without)!!.hasPressure)
    }

    @Test
    fun speedRangeIgnoresNullSamples() {
        val points = listOf(
            point(1, 0, speedMps = null),
            point(2, 1, speedMps = 1.0),
            point(3, 2, speedMps = 3.0),
            point(4, 3, speedMps = null, skipDistance = true, startsSegment = true),
        )

        val profile = TrackProfileBuilder().build(points)!!
        val range = profile.speedRangeMps!!

        assertNull(profile.samples[0].speedMps, "空值不进区间：它连样本都不是")
        assertTrue(range.endInclusive <= 3.0, "上界不该超过真实最大速度，实际 ${range.endInclusive}")
        assertTrue(range.start >= 0.0)
    }

    @Test
    fun shortDistanceUsesTimeAxis() {
        val points = listOf(point(1, 0), point(2, 1))

        val profile = TrackProfileBuilder().build(points)!!

        assertEquals(ProfileAxis.TIME, profile.axis)
    }

    @Test
    fun normalDistanceKeepsDistanceAxis() {
        val profile = TrackProfileBuilder().build(line(30))!!

        assertEquals(ProfileAxis.DISTANCE, profile.axis)
    }

    @Test
    fun elapsedStaysMonotonicWhenClockGoesBackwards() {
        val points = listOf(
            point(1, 0, seconds = 0),
            point(2, 1, seconds = 10),
            point(3, 2, seconds = 4),
            point(4, 3, seconds = 12),
        )

        val profile = TrackProfileBuilder().build(points)!!

        assertTrue(profile.samples[2].elapsedMillis >= profile.samples[1].elapsedMillis)
        assertEquals(profile.samples[1].elapsedMillis, profile.samples[2].elapsedMillis)
    }

    @Test
    fun oneOrNoPointBuildsNothing() {
        assertNull(TrackProfileBuilder().build(emptyList()))
        assertNull(TrackProfileBuilder().build(listOf(point(1, 0))), "一颗点画不出曲线")
    }

    @Test
    fun speedScaleIsPresentAndMatchesFullSeries() {
        val points = line(60) { 100.0 }
        val profile = TrackProfileBuilder().build(points)!!

        val scale = profile.speedScale
        assertNotNull(scale, "有速度样本就该有色带")
        // 等速轨迹：TrackColorScale 会给出 ±1 km/h 的窗口，而不是退化成一个点
        assertTrue(scale!!.maxKmh > scale.minKmh)
    }

    @Test
    fun altitudeRangeCoversSmoothedValues() {
        val points = (0 until 40).map { index ->
            point(seq = index + 1, index = index, altitude = 100.0 + index * 0.5)
        }

        val profile = TrackProfileBuilder().build(points)!!
        val range = profile.altitudeRangeMeters!!

        // 平滑在两端会收一点边，但整体必须落在真实值域之内
        assertTrue(range.start >= 100.0, "下界不该低于真实最低海拔，实际 ${range.start}")
        assertTrue(range.endInclusive <= 120.0, "上界不该高于真实最高海拔，实际 ${range.endInclusive}")
        assertTrue(range.endInclusive - range.start > 15.0, "20 米的爬升不该被平滑抹平")
    }

    @Test
    fun samplesKeepMonotonicDistanceAndTime() {
        val profile = TrackProfileBuilder().build(line(200))!!

        profile.samples.zipWithNext().forEach { (previous, current) ->
            assertTrue(current.distanceMeters >= previous.distanceMeters)
            assertTrue(current.elapsedMillis >= previous.elapsedMillis)
        }
    }

    /**
     * 运动用时只累计“确实在动”的区间。
     *
     * 场景：走两秒、站二十秒、再走两秒。速度平滑是三点尾窗（`SpeedSmoother`），所以停下
     * 之后的头两颗点仍带着走时的均值——判据把这段过渡也算作运动，符合“刚停下那一下还在动”
     * 的直觉，所以这里钉的是**具体哪几个区间计入**，而不是“大概砍掉一半”。
     */
    @Test
    fun movingTotalsSkipStoppedStretch() {
        val points = stoppedTrack(stoppedFrom = 2, stoppedCount = 10)
        val profile = TrackProfileBuilder().build(points)!!

        // 计入的区间：尾窗均值 2.8、1.867、0.933（起走段）与 0.933、1.867（收尾段）
        val counted = listOf(1, 2, 3, 12, 13)
        val distances = TrackMath.cumulativeDistances(points)
        val expectedMeters = counted.sumOf { distances[it] - distances[it - 1] }

        assertEquals(10_000L, profile.movingMillis, "只有 5 个 2 秒区间在动")
        assertEquals(expectedMeters, profile.movingMeters, 1e-6)
        assertEquals(expectedMeters / 10.0, profile.movingAvgSpeedMps!!, 1e-9)
        assertTrue(profile.movingMillis < profile.durationMillis, "整段用时必须比运动用时长")
    }

    @Test
    fun movingTotalsStopAtSegmentGap() {
        // 同样的轨迹，但收尾那段是新开的分段：跨段的空档不能算进运动时间
        val points = stoppedTrack(stoppedFrom = 2, stoppedCount = 10, gapAt = 12)
        val profile = TrackProfileBuilder().build(points)!!

        assertEquals(8_000L, profile.movingMillis, "分段起点那一颗之前的空档要排除")
    }

    @Test
    fun movingAverageIsNullWhenNothingMoves() {
        val points = (0 until 6).map { index -> point(seq = index + 1, index = index, speedMps = 0.0) }
        val profile = TrackProfileBuilder().build(points)!!

        assertEquals(0L, profile.movingMillis)
        assertEquals(0.0, profile.movingMeters, 1e-9)
        assertNull(profile.movingAvgSpeedMps, "没有运动时段就没有运动平均速度，不能给 0")
    }

    @Test
    fun boundsCoverWholeTrack() {
        val points = listOf(
            point(1, 0, latitude = 29.8000, longitude = 121.5500),
            point(2, 1, latitude = 29.8100, longitude = 121.5600),
            point(3, 2, latitude = 29.7900, longitude = 121.5400),
        )
        val profile = TrackProfileBuilder().build(points)!!

        val bounds = profile.bounds!!
        assertEquals(121.5400, bounds.minLongitude, 1e-9)
        assertEquals(121.5600, bounds.maxLongitude, 1e-9)
        assertEquals(29.7900, bounds.minLatitude, 1e-9)
        assertEquals(29.8100, bounds.maxLatitude, 1e-9)
    }

    @Test
    fun boundsIgnoreNonFinitePoints() {
        val points = listOf(
            point(1, 0, latitude = 29.8000, longitude = 121.5500),
            point(2, 1, latitude = Double.NaN, longitude = 121.5600),
            point(3, 2, latitude = 29.8100, longitude = 121.5700),
        )
        val profile = TrackProfileBuilder().build(points)!!

        val bounds = profile.bounds!!
        assertEquals(29.8000, bounds.minLatitude, 1e-9)
        assertEquals(29.8100, bounds.maxLatitude, 1e-9)
        assertEquals(121.5500, bounds.minLongitude, 1e-9)
        assertEquals(121.5700, bounds.maxLongitude, 1e-9)
    }

    /**
     * 走两秒、停一段、再走两秒；每点 2 秒、约 20 米。
     *
     * [gapAt] 给某颗点打上分段起点，用来验“跨段空档不算运动”。
     */
    private fun stoppedTrack(
        stoppedFrom: Int,
        stoppedCount: Int,
        gapAt: Int = -1,
    ): List<TrackPoint> {
        val total = stoppedFrom + stoppedCount + 2
        return (0 until total).map { index ->
            val stopped = index >= stoppedFrom && index < stoppedFrom + stoppedCount
            point(
                seq = index + 1,
                index = index,
                speedMps = if (stopped) 0.0 else 2.8,
                startsSegment = index == gapAt,
            )
        }
    }
}
