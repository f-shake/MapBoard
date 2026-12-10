package com.fshake.mapboard.domain.track

import com.fshake.mapboard.contract.layers.MapViewExtent
import com.fshake.mapboard.domain.model.TrackPoint
import kotlin.math.PI
import kotlin.math.ln
import kotlin.math.tan

/**
 * “打开一条轨迹时，要不要把视点移过去”。
 *
 * 规则只有一条：**这条轨迹完全不在当前视野内时才缩放**。看得见就什么都不动——
 * 多条轨迹做对照时，每勾一条就飞过去一次会让用户手动缩回好几次。
 *
 * 为什么放在 `:domain` 且不碰 Esri：`MapViewExtent` 是 Web Mercator 米、轨迹点是 WGS84 度，
 * 换算与求交全是纯算术，放这里能在 JVM 单测里钉死；`MapRuntime` 只负责按结果决定缩不缩放。
 */
object TrackViewport {

    /** Web Mercator 的赤道半周长（米），与 `MapRuntime` 里生成视点时用的常量一致。 */
    private const val ORIGIN_SHIFT = 20_037_508.342_789_244

    /** Web Mercator 的纬度上限；超过它的点投影会发散。 */
    private const val MAX_MERCATOR_LATITUDE = 85.051_128_779_806_59

    /** 少于两个点画不出线，缩放没有意义。 */
    private const val MIN_POINTS = 2

    /**
     * [points] 是否完全落在 [extent] 之外。
     *
     * 少于两个点时永远返回 false：画不出线，缩放没有意义（哪怕视点还读不到）。
     * [extent] 为 null（地图还没就绪、还没收到视点）时返回 true：宁可多缩放一次，
     * 也不要“勾上了却什么都没看见”。
     *
     * 包围盒取**点最多的那一段**，与 `TrackLayer.fitPoints()` 同一口径——否则一颗跨来源的
     * 假点（模拟器上 fused 报的加州那对）会把盒子撑到整个地球，永远判定“在视野内”。
     */
    fun needsZoom(points: List<TrackPoint>, extent: MapViewExtent?): Boolean {
        val segment = TrackRunPlan.segments(points.map { it.startsSegment })
            .maxByOrNull { it.last - it.first + 1 }
            ?: return false
        if (segment.last - segment.first + 1 < MIN_POINTS) {
            return false
        }
        if (extent == null) {
            return true
        }
        var xMin = Double.POSITIVE_INFINITY
        var yMin = Double.POSITIVE_INFINITY
        var xMax = Double.NEGATIVE_INFINITY
        var yMax = Double.NEGATIVE_INFINITY
        for (index in segment) {
            val point = points[index]
            if (!point.latitude.isFinite() || !point.longitude.isFinite()) {
                // 坐标坏了算不出来：让它缩放到最大段，至少不把用户留在“什么都没有”的画面上
                return true
            }
            val x = toMercatorX(point.longitude)
            val y = toMercatorY(point.latitude)
            if (x < xMin) xMin = x
            if (y < yMin) yMin = y
            if (x > xMax) xMax = x
            if (y > yMax) yMax = y
        }
        return !intersects(xMin, yMin, xMax, yMax, extent)
    }

    /** 两个矩形是否有公共部分；相切也算有（边缘刚好看得见时不必再缩放）。 */
    private fun intersects(
        xMin: Double,
        yMin: Double,
        xMax: Double,
        yMax: Double,
        extent: MapViewExtent,
    ): Boolean = xMin <= extent.xmax && xMax >= extent.xmin && yMin <= extent.ymax && yMax >= extent.ymin

    private fun toMercatorX(longitude: Double): Double = longitude * ORIGIN_SHIFT / 180.0

    private fun toMercatorY(latitude: Double): Double {
        val clamped = latitude.coerceIn(-MAX_MERCATOR_LATITUDE, MAX_MERCATOR_LATITUDE)
        return ln(tan((90.0 + clamped) * PI / 360.0)) * ORIGIN_SHIFT / PI
    }
}
