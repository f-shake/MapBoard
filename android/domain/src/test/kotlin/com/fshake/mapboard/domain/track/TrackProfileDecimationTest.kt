package com.fshake.mapboard.domain.track

import com.fshake.mapboard.domain.model.TrackPoint
import java.time.Instant
import kotlin.math.cos
import kotlin.math.sin
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 降采样：上限、端点、极值、分段断点、单调性。
 *
 * 降采样出错的样子是“曲线看着还行，但拖游标到最陡那段时读数和地图对不上”——
 * 只能靠断言原文钉住。
 */
class TrackProfileDecimationTest {

    private val start: Instant = Instant.parse("2026-12-05T06:00:00Z")

    /** 一条两万点的长途：速度与海拔都在缓慢起伏，中间放一个明显的速度尖峰。 */
    private fun longTrack(count: Int = 20_000): List<TrackPoint> = (0 until count).map { index ->
        val speed = if (index == 12_345) 40.0 else 2.5 + 1.5 * cos(index / 300.0)
        TrackPoint(
            seq = index + 1,
            latitude = 29.8000 + index * 0.00002,
            longitude = 121.5500,
            altitudeMeters = 100.0 + 60.0 * sin(index / 2_000.0),
            accuracyMeters = 4f,
            speedMps = speed,
            // 每秒一颗：两万点约等于五个半小时的长途
            timeUtc = start.plusSeconds(index.toLong()),
        )
    }

    @Test
    fun longTrackIsDecimatedUnderLimit() {
        val profile = TrackProfileBuilder(decimateLimit = 1200).build(longTrack())!!

        assertTrue(profile.decimated)
        assertTrue(profile.samples.size <= 1200, "降采样后必须落在上限内，实际 ${profile.samples.size}")
        assertTrue(profile.samples.size >= 200, "也不能降成一团糊，实际 ${profile.samples.size}")
        assertEquals(20_000, profile.sourcePointCount)
    }

    @Test
    fun shortTrackIsNotDecimated() {
        val profile = TrackProfileBuilder(decimateLimit = 1200).build(longTrack(600))!!

        assertFalse(profile.decimated)
        assertEquals(600, profile.samples.size)
    }

    @Test
    fun decimationKeepsFirstAndLastSample() {
        val profile = TrackProfileBuilder(decimateLimit = 1200).build(longTrack())!!

        assertEquals(0, profile.samples.first().sourceIndex, "起点不在，曲线的左端会凭空错位")
        assertEquals(19_999, profile.samples.last().sourceIndex)
    }

    @Test
    fun decimationKeepsSpeedAndAltitudeExtremes() {
        val points = longTrack()
        // 不降采样的那一份才是“真值”：拿它找出最快与最高的原始下标
        val full = TrackProfileBuilder(decimateLimit = 1_000_000).build(points)!!
        val fastest = full.samples.filter { it.speedMps != null }.maxByOrNull { it.speedMps!! }!!.sourceIndex
        val highest = full.samples.filter { it.altitudeMeters != null }.maxByOrNull { it.altitudeMeters!! }!!.sourceIndex

        val decimated = TrackProfileBuilder(decimateLimit = 1200).build(points)!!

        assertTrue(decimated.samples.any { it.sourceIndex == fastest }, "速度峰值被抽掉了")
        assertTrue(decimated.samples.any { it.sourceIndex == highest }, "海拔最高点被抽掉了")
    }

    @Test
    fun decimationKeepsEverySegmentBreak() {
        val points = longTrack().mapIndexed { index, point ->
            if (index % 3_000 == 0) {
                point.copy(startsSegment = true, skipDistance = true)
            } else {
                point
            }
        }

        val profile = TrackProfileBuilder(decimateLimit = 1200).build(points)!!

        assertEquals(
            points.count { it.startsSegment },
            profile.samples.count { it.breaksBefore },
            "断点少一个，图上就会多出一条横跨两段的假线",
        )
    }

    @Test
    fun decimatedSamplesKeepStrictSourceOrder() {
        val profile = TrackProfileBuilder(decimateLimit = 1200).build(longTrack())!!

        profile.samples.zipWithNext().forEach { (previous, current) ->
            assertTrue(
                current.sourceIndex > previous.sourceIndex,
                "样本必须按原始顺序递增：${previous.sourceIndex} → ${current.sourceIndex}",
            )
        }
    }

    @Test
    fun denseSegmentBreaksFallBackToStrideSampling() {
        // 每个点都是断点：断点就占了整个预算，只能退化成等距抽样，但上限与首尾仍要守住
        val points = longTrack(4_000).map { it.copy(startsSegment = true, skipDistance = true) }

        val profile = TrackProfileBuilder(decimateLimit = 1200).build(points)!!

        assertTrue(profile.samples.size <= 1200, "实际 ${profile.samples.size}")
        assertEquals(0, profile.samples.first().sourceIndex)
        assertEquals(3_999, profile.samples.last().sourceIndex)
        profile.samples.zipWithNext().forEach { (previous, current) ->
            assertTrue(current.sourceIndex > previous.sourceIndex)
        }
    }

    @Test
    fun totalDistanceIsComputedOnFullSeries() {
        val points = longTrack()
        val profile = TrackProfileBuilder(decimateLimit = 1200).build(points)!!

        assertEquals(TrackMath.cumulativeDistances(points).last(), profile.totalMeters, 1e-6)
        assertEquals(
            (points.size - 1).toLong() * 1000,
            profile.durationMillis,
            "时长按原始点算，不受降采样影响",
        )
    }
}
