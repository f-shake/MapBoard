package com.fshake.mapboard.domain.track

import com.fshake.mapboard.domain.model.GeoPoint
import com.fshake.mapboard.domain.model.TrackPoint
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 几何与统计：haversine 距离、速度、累计统计、滑动均值。
 */
class TrackMathTest {

    private fun point(seq: Int, latitude: Double, longitude: Double, offsetSeconds: Long, altitude: Double? = null) =
        TrackPoint(
            seq = seq,
            latitude = latitude,
            longitude = longitude,
            altitudeMeters = altitude,
            accuracyMeters = 5f,
            speedMps = null,
            timeUtc = Instant.parse("2026-12-05T06:00:00Z").plusSeconds(offsetSeconds),
        )

    @Test
    fun accumulatorAndReplayAgreeAcrossSegmentBreak() {
        // D9：面板的数字（逐点累加）与气泡/GPX 的数字（从点重放）必须是同一口径，
        // 换定位来源那一跳谁都不该算进里程
        val points = listOf(
            point(1, 29.8000, 121.5500, 0),
            point(2, 29.8010, 121.5500, 2),
            point(3, 29.8020, 121.5500, 4).copy(skipDistance = true),
            point(4, 29.8030, 121.5500, 6),
            point(5, 29.8040, 121.5500, 8),
        )

        val accumulator = TrackStatsAccumulator(Instant.parse("2026-12-05T06:00:00Z"))
        var stats = accumulator.snapshot(Instant.parse("2026-12-05T06:00:08Z"))
        points.forEach { stats = accumulator.add(it) }
        val replay = TrackMath.cumulativeDistances(points).last()

        assertEquals(replay, stats.distanceMeters, 1e-6, "两处里程必须一致")
        assertEquals(5, stats.pointCount, "每个点都算，只是跳变那一段不累加距离")
    }

    @Test
    fun oneDegreeOfLatitudeIsAbout111Kilometres() {
        val distance = TrackMath.distanceMeters(GeoPoint(0.0, 0.0), GeoPoint(1.0, 0.0))

        assertEquals(111_194.9, distance, 60.0)
    }

    @Test
    fun distanceIsSymmetric() {
        val a = GeoPoint(29.87, 121.55)
        val b = GeoPoint(29.88, 121.56)

        assertEquals(TrackMath.distanceMeters(a, b), TrackMath.distanceMeters(b, a), 0.001)
    }

    @Test
    fun speedUsesTimeDifferenceInSeconds() {
        val a = point(1, 0.0, 0.0, 0)
        val b = point(2, 0.0001, 0.0, 1) // 11.1 m in 1 s

        assertEquals(11.1, TrackMath.speedMps(a, b)!!, 0.2)
    }

    @Test
    fun speedIsNullWhenTimeDoesNotAdvance() {
        val a = point(1, 0.0, 0.0, 5)
        val b = point(2, 0.0001, 0.0, 5)

        assertNull(TrackMath.speedMps(a, b))
    }

    @Test
    fun accumulatorCountsPointsAndDistance() {
        val accumulator = TrackStatsAccumulator(Instant.parse("2026-12-05T06:00:00Z"))

        accumulator.add(point(1, 0.0, 0.0, 0))
        accumulator.add(point(2, 0.0001, 0.0, 2))
        val stats = accumulator.add(point(3, 0.0002, 0.0, 4))

        assertEquals(3, stats.pointCount)
        assertEquals(22.2, stats.distanceMeters, 0.5)
        assertEquals(4_000L, stats.durationMillis)
        assertEquals(5.6, stats.avgSpeedMps!!, 0.3)
        assertEquals(5.6, stats.currentSpeedMps!!, 0.3)
    }

    @Test
    fun accumulatorIgnoresSmallAltitudeNoise() {
        val accumulator = TrackStatsAccumulator(Instant.parse("2026-12-05T06:00:00Z"))

        accumulator.add(point(1, 0.0, 0.0, 0, altitude = 10.0))
        accumulator.add(point(2, 0.0001, 0.0, 2, altitude = 10.5))
        val stats = accumulator.add(point(3, 0.0002, 0.0, 4, altitude = 11.0))

        assertEquals(0.0, stats.ascentMeters, 0.001)
    }

    @Test
    fun accumulatorAddsRealAscent() {
        val accumulator = TrackStatsAccumulator(Instant.parse("2026-12-05T06:00:00Z"))

        accumulator.add(point(1, 0.0, 0.0, 0, altitude = 10.0))
        val stats = accumulator.add(point(2, 0.0001, 0.0, 2, altitude = 15.0))

        assertEquals(5.0, stats.ascentMeters, 0.001)
    }

    @Test
    fun accumulatorReportsNoAverageBeforeElapsedTime() {
        val accumulator = TrackStatsAccumulator(Instant.parse("2026-12-05T06:00:00Z"))

        val stats = accumulator.add(point(1, 0.0, 0.0, 0))

        assertEquals(1, stats.pointCount)
        assertEquals(0.0, stats.distanceMeters, 0.001)
        assertNull(stats.avgSpeedMps)
    }

    @Test
    fun segmentStartSkipsDistanceAndSpeedForThatPoint() {
        val accumulator = TrackStatsAccumulator(Instant.parse("2026-12-05T06:00:00Z"))
        accumulator.add(point(1, 0.0, 0.0, 0))

        // 换来源：这一颗离上一颗几公里，但那不是走出来的距离，也不该进最大速度
        accumulator.add(point(2, 0.01, 0.0, 2).copy(skipDistance = true))
        val stats = accumulator.add(point(3, 0.0101, 0.0, 4))

        assertEquals(3, stats.pointCount)
        assertEquals(11.1, stats.distanceMeters, 0.2)
        assertEquals(5.6, stats.maxSpeedMps!!, 0.3)
    }

    @Test
    fun smootherAveragesLastThreeValues() {
        val smoother = SpeedSmoother(3)

        assertEquals(1.0, smoother.add(1.0), 0.001)
        assertEquals(1.5, smoother.add(2.0), 0.001)
        assertEquals(2.0, smoother.add(3.0), 0.001)
        assertEquals(11.0 / 3.0, smoother.add(6.0), 0.001)

        smoother.reset()
        assertTrue(smoother.add(4.0) == 4.0)
    }

    // ---- 逐点累计距离（气泡用） ----

    @Test
    fun cumulativeDistancesStartAtZeroAndGrowByEachLeg() {
        val points = listOf(
            point(1, 0.0, 0.0, 0),
            point(2, 0.001, 0.0, 2),
            point(3, 0.002, 0.0, 4),
        )

        val distances = TrackMath.cumulativeDistances(points)

        assertEquals(3, distances.size)
        assertEquals(0.0, distances[0], 0.001)
        assertEquals(111.2, distances[1], 0.5)
        assertEquals(222.4, distances[2], 0.5)
    }

    @Test
    fun cumulativeDistancesSkipSegmentBreaks() {
        val points = listOf(
            point(1, 0.0, 0.0, 0),
            // 换来源：这一跳不是走出来的，累计距离不能因此多出 1.1 公里
            point(2, 0.01, 0.0, 2).copy(skipDistance = true),
            point(3, 0.011, 0.0, 4),
        )

        val distances = TrackMath.cumulativeDistances(points)

        assertEquals(0.0, distances[1], 0.001, "分段起点自身不增加里程")
        assertEquals(111.2, distances[2], 0.5)
    }

    @Test
    fun cumulativeDistancesOfSinglePointAndEmptyList() {
        assertEquals(listOf(0.0), TrackMath.cumulativeDistances(listOf(point(1, 0.0, 0.0, 0))))
        assertTrue(TrackMath.cumulativeDistances(emptyList()).isEmpty())
    }

    @Test
    fun cumulativeDistancesMatchAccumulatorTotal() {
        val points = (0 until 12).map { index ->
            point(index + 1, index * 0.0004, index * 0.0003, index * 2L)
        }

        val total = TrackMath.cumulativeDistances(points).last()
        val accumulator = TrackStatsAccumulator(Instant.parse("2026-12-05T06:00:00Z"))
        var stats = accumulator.snapshot(Instant.parse("2026-12-05T06:00:00Z"))
        points.forEach { stats = accumulator.add(it) }

        assertEquals(stats.distanceMeters, total, 0.001, "气泡的累计距离必须与面板总里程同一口径")
    }
}


