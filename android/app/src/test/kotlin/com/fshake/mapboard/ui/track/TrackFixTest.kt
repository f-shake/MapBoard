package com.fshake.mapboard.ui.track

import com.fshake.mapboard.domain.model.LocationSample
import com.fshake.mapboard.domain.model.TrackPoint
import com.fshake.mapboard.domain.model.TrackSession
import com.fshake.mapboard.domain.model.TrackSessionState
import com.fshake.mapboard.domain.model.TrackStats
import com.fshake.mapboard.domain.model.TrackStatus
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * 统计网格里「经度 / 纬度 / 海拔 / 方向」四格的取值规则。
 *
 * 规则只有一条：**先看用户正在看哪条轨迹**。记录中取实时采样（带方向），
 * 查看历史时取那条轨迹的最后一个点（库里没有方向这一列，所以方向给占位）。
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

    private fun point(lat: Double, lon: Double, alt: Double?) = TrackPoint(
        seq = 1,
        latitude = lat,
        longitude = lon,
        altitudeMeters = alt,
        accuracyMeters = 5f,
        speedMps = 1.0,
        timeUtc = Instant.parse("2026-12-06T06:00:00Z"),
    )

    @Test
    fun `recording uses the live sample including heading`() {
        val state = TrackUiState(liveFix = sample(30.1, 120.2, 12.0, 135.0))

        val fix = fixOf(state)

        assertEquals(120.2, fix.longitude)
        assertEquals(30.1, fix.latitude)
        assertEquals(12.0, fix.altitudeMeters)
        assertEquals(135.0, fix.headingDegrees)
    }

    @Test
    fun `viewing a history track uses its last point and has no heading`() {
        val state = TrackUiState(
            selectedId = 7,
            selectedLastPoint = point(29.9, 121.1, 88.0),
            // 实时采样仍在更新，但它不属于这条历史轨迹
            liveFix = sample(30.1, 120.2, 12.0, 90.0),
        )

        val fix = fixOf(state)

        assertEquals(121.1, fix.longitude)
        assertEquals(29.9, fix.latitude)
        assertEquals(88.0, fix.altitudeMeters)
        assertNull(fix.headingDegrees, "库里不存方向：历史轨迹这一格只能是占位符")
    }

    @Test
    fun `resumed recording keeps the coordinates fresh and takes the heading from the live sample`() {
        // 续记走的是“先按历史把最后一点读出来、再接着记”：位置必须跟着新点走，
        // 方向只有实时采样里有（库里不存），两件事都由 showsRecording 区分
        val recording = TrackSessionState.Recording(
            session = TrackSession(
                id = 12,
                name = "20261206-153525",
                startedAtUtc = Instant.parse("2026-12-06T06:00:00Z"),
                endedAtUtc = null,
                status = TrackStatus.RECORDING,
                stats = TrackStats.Empty,
                gpxFile = null,
            ),
            resumed = true,
        )
        val state = TrackUiState(
            session = recording,
            selectedId = 12,
            selectedLastPoint = point(30.2, 120.3, 20.0),
            liveFix = sample(30.2, 120.3, 21.5, 45.0),
        )

        val fix = fixOf(state)

        assertEquals(120.3, fix.longitude)
        assertEquals(30.2, fix.latitude)
        assertEquals(20.0, fix.altitudeMeters, "位置取库里最后一个点")
        assertEquals(45.0, fix.headingDegrees, "方向取实时采样")
    }

    @Test
    fun `nothing known yet leaves all four cells empty`() {
        val fix = fixOf(TrackUiState())

        assertNull(fix.latitude)
        assertNull(fix.longitude)
        assertNull(fix.altitudeMeters)
        assertNull(fix.headingDegrees)
    }

    @Test
    fun `selected track without points falls back to the live sample`() {
        // 选中的会话一个点都没有（比如刚建的会话）：没有“最后一点”可用，
        // 此时退回实时采样比显示四个破折号更有用
        val state = TrackUiState(
            selectedId = 9,
            selectedLastPoint = null,
            liveFix = sample(30.3, 120.4, null, null),
        )

        val fix = fixOf(state)

        assertEquals(120.4, fix.longitude)
        assertEquals(30.3, fix.latitude)
        assertNull(fix.altitudeMeters)
    }
}
