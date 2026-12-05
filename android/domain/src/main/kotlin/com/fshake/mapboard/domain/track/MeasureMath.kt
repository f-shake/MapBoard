package com.fshake.mapboard.domain.track

import com.fshake.mapboard.domain.model.GeoPoint
import kotlin.math.abs
import kotlin.math.sin

/**
 * 量算：路径长度与多边形面积。
 *
 * 长度直接复用 [TrackMath.distanceMeters]（haversine，与轨迹里程同一口径）；
 * 面积用球面多边形公式而不是投影后算平面：Web Mercator 在高纬会把面积放大 1/cos²(φ)
 * 倍，在杭州（φ≈30°）就已经差 33%，量出来的数没法看。
 */
object MeasureMath {

    /**
     * 球面多边形面积（平方米）。
     *
     * 公式 `A = |Σ (λᵢ₊₁ - λᵢ) · (2 + sin φᵢ + sin φᵢ₊₁)| · R² / 2` 是球面多边形面积的
     * 通用近似（Chamberlain & Duquette）；点按顺序连成闭合环，少于 3 点返回 0。
     * 对几百米到几百公里的量级，误差远小于 GPS 本身。
     */
    fun polygonAreaSquareMeters(points: List<GeoPoint>): Double {
        if (points.size < 3) {
            return 0.0
        }
        var sum = 0.0
        for (index in points.indices) {
            val current = points[index]
            val next = points[(index + 1) % points.size]
            val lat1 = Math.toRadians(current.latitude)
            val lat2 = Math.toRadians(next.latitude)
            val lon1 = Math.toRadians(current.longitude)
            val lon2 = Math.toRadians(next.longitude)
            sum += (lon2 - lon1) * (2 + sin(lat1) + sin(lat2))
        }
        return abs(sum) * TrackMath.EARTH_RADIUS_M * TrackMath.EARTH_RADIUS_M / 2.0
    }

    /**
     * 折线长度（米）：按点顺序累加，不做分段跳过。
     *
     * 量算的点都是用户一下一下点出来的，没有“换定位来源”这回事，所以不像轨迹那样
     * 跳过 `startsSegment`。
     */
    fun pathLengthMeters(points: List<GeoPoint>): Double {
        if (points.size < 2) {
            return 0.0
        }
        var total = 0.0
        for (index in 1 until points.size) {
            total += TrackMath.distanceMeters(points[index - 1], points[index])
        }
        return total
    }
}
