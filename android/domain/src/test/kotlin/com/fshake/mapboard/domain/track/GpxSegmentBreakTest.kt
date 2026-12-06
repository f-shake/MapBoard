package com.fshake.mapboard.domain.track

import com.fshake.mapboard.domain.model.TrackPoint
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 导出时要不要断段：时间断档断，换来源断，静止不断。
 */
class GpxSegmentBreakTest {

    private val base = Instant.parse("2026-12-06T02:00:00Z")

    private fun point(seconds: Long, startsSegment: Boolean = false): TrackPoint = TrackPoint(
        seq = seconds.toInt(),
        latitude = 29.8,
        longitude = 121.5,
        altitudeMeters = null,
        accuracyMeters = null,
        speedMps = null,
        timeUtc = base.plusSeconds(seconds),
        startsSegment = startsSegment,
    )

    @Test
    fun `short gap stays in one segment`() {
        assertFalse(GpxFormat.shouldBreakSegment(point(0), point(120)))
    }

    @Test
    fun `gap over five minutes starts a new segment`() {
        assertTrue(GpxFormat.shouldBreakSegment(point(0), point(6 * 60)))
    }

    @Test
    fun `provider switch always starts a new segment`() {
        assertTrue(GpxFormat.shouldBreakSegment(point(0), point(2, startsSegment = true)))
    }
}
