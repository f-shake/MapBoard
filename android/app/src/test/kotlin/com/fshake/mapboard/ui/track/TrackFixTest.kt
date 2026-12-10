package com.fshake.mapboard.ui.track

import com.fshake.mapboard.domain.model.LocationSample
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * 统计网格里「经度 / 纬度 / 海拔 / 方向」四格的取值规则。
 *
 * A13 之后规则只剩一条：**永远取实时采样**。这张网格只在记录中/收尾中出现，数字就是
 * “我正在记的这条”；想看某条历史轨迹的末点坐标去详情页。早先这里会按“选中”去取历史轨迹
 * 的最后一个点，于是出现“面板标题写记录中、坐标却是别人”的矛盾。
 */
class TrackFixTest {

    private fun sample(lat: Double, lon: Double, alt: Double?, bearing: Double?) = LocationSample(
        latitude = lat,
        longitude = lon,
        altitudeMeters = alt,
        accuracyMeters = 5f,
        speedMps = 1.0,
        bearingDegrees = bearing,
        timeUtc = Instant.parse("2026-12-06T06:00:00Z"),
        provider = "gps",
    )

    @Test
    fun `live sample fills all four cells with heading`() {
        val state = TrackUiState(liveFix = sample(30.1, 120.2, 12.0, 135.0))

        val fix = fixOf(state)

        assertEquals(120.2, fix.longitude)
        assertEquals(30.1, fix.latitude)
        assertEquals(12.0, fix.altitudeMeters)
        assertEquals(135.0, fix.headingDegrees)
    }

    @Test
    fun `missing altitude and heading stay empty instead of faking zeros`() {
        val state = TrackUiState(liveFix = sample(30.3, 120.4, null, null))

        val fix = fixOf(state)

        assertEquals(120.4, fix.longitude)
        assertEquals(30.3, fix.latitude)
        assertNull(fix.altitudeMeters)
        assertNull(fix.headingDegrees)
    }

    @Test
    fun `nothing known yet leaves all four cells empty`() {
        val fix = fixOf(TrackUiState())

        assertNull(fix.latitude)
        assertNull(fix.longitude)
        assertNull(fix.altitudeMeters)
        assertNull(fix.headingDegrees)
    }
}
