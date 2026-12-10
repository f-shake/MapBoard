package com.fshake.mapboard.domain.track

import com.fshake.mapboard.contract.layers.MapViewExtent
import com.fshake.mapboard.domain.model.TrackPoint
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * “打开一条轨迹时要不要缩放”的判定。
 *
 * 参考点 (30°N, 120°E) 在 Web Mercator 下约是 (13 358 338.9, 3 503 549.8) 米，
 * 下面用它构造视野，避免把换算公式再抄一遍进用例。
 */
class TrackViewportTest {

    @Test
    fun nullViewpointAlwaysZooms() {
        // 地图还没就绪时宁可多缩放一次，也不要“勾上了却什么都没看见”
        assertTrue(TrackViewport.needsZoom(listOf(point(30.0, 120.0), point(30.01, 120.01)), null))
    }

    @Test
    fun trackInsideViewportDoesNotZoom() {
        assertFalse(
            TrackViewport.needsZoom(
                listOf(point(30.0, 120.0), point(30.01, 120.01)),
                viewport(13_358_338.9, 3_503_549.8, 20_000.0),
            ),
        )
    }

    @Test
    fun trackOutsideViewportZooms() {
        assertTrue(
            TrackViewport.needsZoom(
                listOf(point(30.0, 120.0), point(30.01, 120.01)),
                // 视野挪到 (0°, 0°) 附近，与轨迹没有交集
                viewport(0.0, 0.0, 20_000.0),
            ),
        )
    }

    @Test
    fun partiallyVisibleTrackDoesNotZoom() {
        // 视野右边缘正好压住参考点的西侧：只要还有一部分看得见就不动视点
        assertFalse(
            TrackViewport.needsZoom(
                listOf(point(30.0, 120.0), point(30.01, 120.01)),
                MapViewExtent(
                    xmin = 13_300_000.0,
                    ymin = 3_400_000.0,
                    xmax = 13_358_400.0,
                    ymax = 3_503_600.0,
                    wkid = 102100,
                    latestWkid = 3857,
                ),
            ),
        )
    }

    @Test
    fun singlePointNeverZooms() {
        assertFalse(TrackViewport.needsZoom(listOf(point(30.0, 120.0)), null))
        assertFalse(TrackViewport.needsZoom(listOf(point(30.0, 120.0)), viewport(0.0, 0.0, 1_000.0)))
    }

    @Test
    fun crossSourceFakePointDoesNotShrinkTheBoundingBox() {
        // 模拟器上 fused 报过加州、gps 在杭州：那颗假点自己另起一段，
        // 包围盒必须取“点最多的那一段”，否则盒子会被撑到整个地球、永远判定在视野内
        val points = listOf(
            point(30.0, 120.0),
            point(30.0002, 120.0002),
            point(37.42, -122.08, startsSegment = true),
        )

        assertFalse(
            TrackViewport.needsZoom(points, viewport(13_358_338.9, 3_503_549.8, 20_000.0)),
        )
    }

    @Test
    fun nonFiniteCoordinatesZoomInsteadOfCrashing() {
        assertTrue(
            TrackViewport.needsZoom(
                listOf(point(Double.NaN, 120.0), point(30.01, 120.01)),
                viewport(13_358_338.9, 3_503_549.8, 20_000.0),
            ),
        )
    }

    private fun point(latitude: Double, longitude: Double, startsSegment: Boolean = false) = TrackPoint(
        seq = 1,
        latitude = latitude,
        longitude = longitude,
        altitudeMeters = null,
        accuracyMeters = null,
        speedMps = null,
        timeUtc = Instant.parse("2026-12-10T00:00:00Z"),
        startsSegment = startsSegment,
    )

    private fun viewport(centerX: Double, centerY: Double, halfSpan: Double) = MapViewExtent(
        xmin = centerX - halfSpan,
        ymin = centerY - halfSpan,
        xmax = centerX + halfSpan,
        ymax = centerY + halfSpan,
        wkid = 102100,
        latestWkid = 3857,
    )
}
