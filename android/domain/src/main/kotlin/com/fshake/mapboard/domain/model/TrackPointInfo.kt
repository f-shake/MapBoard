package com.fshake.mapboard.domain.model

import java.time.Instant

/**
 * 点轨迹时气泡要显示的一个点的信息。
 *
 * [distanceMeters] 是从轨迹起点累计到该点的里程（按 `startsSegment` 跳过来源切换造成的
 * 跳变），不是两点之间的距离。库里没有逐点累计距离，这个值由 `TrackMath.cumulativeDistances`
 * 重放得出——与停止时重算 GPX 统计用的是同一套口径，所以气泡里的数字不会和面板对不上。
 */
data class TrackPointInfo(
    val seq: Int,
    val timeUtc: Instant,
    val speedMps: Double?,
    val altitudeMeters: Double?,
    val accuracyMeters: Float?,
    val distanceMeters: Double,
)
