package com.fshake.mapboard.domain.track

import com.fshake.mapboard.domain.model.LocationSample
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 静止补点（A6 的 D6）：人站着不动时，至少每分钟记一颗，别让停留段变成几十年的空档。
 */
class TrackStaticTickTest {

    private val base = Instant.parse("2026-12-06T02:00:00Z")

    private fun sample(metersNorth: Double, seconds: Long): LocationSample = LocationSample(
        latitude = 29.8 + metersNorth / 111_194.93,
        longitude = 121.5,
        altitudeMeters = null,
        accuracyMeters = 5f,
        speedMps = null,
        bearingDegrees = null,
        timeUtc = base.plusSeconds(seconds),
        provider = "gps",
    )

    /** 先走几步把会话开起来（首颗只当确认样本，不保证落库）。 */
    private fun TrackPointFilter.prime(): TrackPointFilter {
        offer(sample(0.0, 0))
        offer(sample(10.0, 2))
        offer(sample(20.0, 4))
        return this
    }

    @Test
    fun `standing still longer than a minute records one point`() {
        val filter = TrackPointFilter().prime()

        // 30 秒后再报同一个位置：还不到补点时机，丢掉
        assertFalse(filter.offer(sample(20.0, 34)).accepted)
        // 过了 60 秒：补一颗，否则 GPX 里这一段是空的
        assertTrue(filter.offer(sample(20.0, 66)).accepted)
    }

    @Test
    fun `static ticks do not restart a dead session`() {
        // 一台“永远报同一个点”的来源不能靠补点凭空开出一段会话
        val filter = TrackPointFilter()

        assertFalse(filter.offer(sample(0.0, 0)).accepted)
        assertFalse(filter.offer(sample(0.0, 66)).accepted)
        assertFalse(filter.offer(sample(0.0, 200)).accepted)
    }
}
