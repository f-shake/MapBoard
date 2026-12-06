package com.fshake.mapboard.domain.track

import com.fshake.mapboard.domain.model.LocationSample
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * “跳过距离”与“图上断线”是两个标记（A5 v4）。
 *
 * 以前它们共用 `starts_segment`：换一次定位来源就在轨迹上留一个洞，哪怕两个来源的位置
 * 只差几米。拆开之后：换来源一定跳过距离（两个锚点不可比），只有确实隔着一次不可信的
 * 跳跃时才断线。
 */
class TrackSegmentFlagsTest {

    private val base = Instant.parse("2026-12-06T06:00:00Z")

    private fun sample(
        metersNorth: Double,
        seconds: Long,
        provider: String = "gps",
    ): LocationSample = LocationSample(
        latitude = metersNorth / 111_194.93,
        longitude = 0.0,
        altitudeMeters = null,
        accuracyMeters = 5f,
        speedMps = null,
        bearingDegrees = null,
        timeUtc = base.plusSeconds(seconds),
        provider = provider,
    )

    /** 让过滤器进入“已开记录”：同一来源连续两颗都在动。 */
    private fun TrackPointFilter.prime() {
        assertFalse(offer(sample(0.0, 0)).accepted)
        assertTrue(offer(sample(2.8, 2)).accepted)
    }

    @Test
    fun normalContinuationMarksNothing() {
        val filter = TrackPointFilter().apply { prime() }

        val decision = filter.offer(sample(5.6, 4))

        assertTrue(decision.accepted)
        assertFalse(decision.skipDistance, "同来源正常前进不该跳过距离")
        assertFalse(decision.breakLine, "同来源正常前进不该断线")
    }

    @Test
    fun nearbyProviderHandoverSkipsDistanceButKeepsLine() {
        val filter = TrackPointFilter().apply { prime() }

        // fused 在 5.6 m 处接手：与 gps 的最后一点只差 2.8 m，画面上不该出现缺口。
        // 时间要拉过 15 秒的“来源粘滞”保持窗，否则 fused 会被判成非当前来源
        val decision = filter.offer(sample(5.6, 20, provider = "fused"))

        assertTrue(decision.accepted)
        assertTrue(decision.skipDistance, "换来源必须跳过距离，否则两个锚点之间会多算")
        assertFalse(decision.breakLine, "两点只差几米时不该在轨迹上留洞")
    }

    @Test
    fun farProviderHandoverAlsoBreaksLine() {
        val filter = TrackPointFilter().apply { prime() }

        // 2 km 外接手（58 秒、约 34 m/s，仍在人的极限内）：既跳距离也断线
        val decision = filter.offer(sample(2000.0, 60, provider = "fused"))

        assertTrue(decision.accepted)
        assertTrue(decision.skipDistance)
        assertTrue(decision.breakLine, "相差几公里时连线会画出一条假线")
    }

    @Test
    fun sameProviderJumpBreaksLine() {
        val filter = TrackPointFilter().apply { prime() }

        // 同一来源突然跑到 2 km 外（隧道出口、位置切换）：收下，但断开并跳过距离
        val decision = filter.offer(sample(2000.0, 60))

        assertTrue(decision.accepted)
        assertTrue(decision.skipDistance)
        assertTrue(decision.breakLine)
    }
}
