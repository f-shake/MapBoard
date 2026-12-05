package com.fshake.mapboard.domain.track

import com.fshake.mapboard.domain.model.GeoPoint
import com.fshake.mapboard.domain.model.TrackPoint
import com.fshake.mapboard.domain.model.TrackStats
import java.time.Instant
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 轨迹的几何与统计计算。
 *
 * 全部是纯函数/纯状态机：不碰时间源、不碰文件，单测里给固定输入就能断言。
 * 距离用 haversine 而不是平面近似——野外一条轨迹几十公里，平面近似的误差在
 * 高纬度会到千分之几，累计起来足够让里程数字看着不对。
 */
object TrackMath {

    /** 地球平均半径（IUGG 推荐值）。 */
    const val EARTH_RADIUS_M: Double = 6_371_008.8

    /** 相邻点爬升的噪声门限：小于它的小幅上下震荡不计入累计爬升。 */
    const val ASCENT_THRESHOLD_M: Double = 2.0

    fun distanceMeters(a: GeoPoint, b: GeoPoint): Double = distanceMeters(
        aLat = a.latitude,
        aLon = a.longitude,
        bLat = b.latitude,
        bLon = b.longitude,
    )

    fun distanceMeters(aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double {
        val dLat = Math.toRadians(bLat - aLat)
        val dLon = Math.toRadians(bLon - aLon)
        val lat1 = Math.toRadians(aLat)
        val lat2 = Math.toRadians(bLat)
        val h = sin(dLat / 2).let { it * it } +
            cos(lat1) * cos(lat2) * sin(dLon / 2).let { it * it }
        return 2 * EARTH_RADIUS_M * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    /**
     * 逐个点的累计里程（米），与输入等长、首项 0.0。
     *
     * 规则与 [TrackStatsAccumulator] 完全一致：`startsSegment` 为真的点跳过与上一点的距离
     * （换定位来源的那一跳不是走出来的）。气泡里的“累计距离”与面板里的总里程因此永远对得上，
     * 不会出现“点到第 100 个点显示 1.24 km，面板显示 1.19 km”。
     */
    fun cumulativeDistances(points: List<TrackPoint>): List<Double> {
        if (points.isEmpty()) {
            return emptyList()
        }
        val result = ArrayList<Double>(points.size)
        var total = 0.0
        result += 0.0
        for (index in 1 until points.size) {
            val point = points[index]
            if (!point.startsSegment) {
                total += distanceMeters(points[index - 1].asGeoPoint(), point.asGeoPoint())
            }
            result += total
        }
        return result
    }

    /** 两点之间的平均速度（m/s）；时间不递增时返回 null，不返回 NaN。 */
    fun speedMps(previous: TrackPoint, current: TrackPoint): Double? {
        val millis = current.timeUtc.toEpochMilli() - previous.timeUtc.toEpochMilli()
        if (millis <= 0L) return null
        return distanceMeters(previous.asGeoPoint(), current.asGeoPoint()) * 1000.0 / millis
    }
}

/**
 * 增量累计统计。
 *
 * 记录中每次接受一个点就 `add`，面板数字因此每 2 秒就能刷新，不用每帧扫一遍库。
 * 停止时仓储会改用“从库里的点重算”的路径，这两个结果必须一致（有单测守着）。
 */
class TrackStatsAccumulator(private val startedAtUtc: Instant) {

    private var pointCount = 0
    private var distanceMeters = 0.0
    private var ascentMeters = 0.0
    private var maxSpeedMps: Double? = null
    private var lastSpeedMps: Double? = null
    private var lastPoint: TrackPoint? = null

    /**
     * 累计一个点。
     *
     * [TrackPoint.startsSegment] 为真表示“与上一点之间隔着一次来源切换”，这一段不参与
     * 距离、爬升与最大速度的累计——否则一次基站→卫星的切换会凭空多出上千公里。
     */
    fun add(point: TrackPoint): TrackStats {
        val previous = lastPoint
        val broken = point.startsSegment
        if (previous != null && !broken) {
            distanceMeters += TrackMath.distanceMeters(previous.asGeoPoint(), point.asGeoPoint())
            val previousAltitude = previous.altitudeMeters
            val currentAltitude = point.altitudeMeters
            if (previousAltitude != null && currentAltitude != null) {
                val delta = currentAltitude - previousAltitude
                if (delta >= TrackMath.ASCENT_THRESHOLD_M) ascentMeters += delta
            }
        }
        pointCount += 1
        lastPoint = point
        if (!broken) {
            val speed = point.speedMps ?: previous?.let { TrackMath.speedMps(it, point) }
            if (speed != null && speed.isFinite()) {
                lastSpeedMps = speed
                val current = maxSpeedMps
                if (current == null || speed > current) maxSpeedMps = speed
            }
        }
        return snapshot(point.timeUtc)
    }

    fun snapshot(nowUtc: Instant): TrackStats {
        val last = lastPoint
        val durationMillis = if (last == null) {
            0L
        } else {
            (last.timeUtc.toEpochMilli() - startedAtUtc.toEpochMilli()).coerceAtLeast(0L)
        }
        val avg = if (durationMillis > 0L) distanceMeters / (durationMillis / 1000.0) else null
        return TrackStats(
            pointCount = pointCount,
            distanceMeters = distanceMeters,
            durationMillis = durationMillis,
            currentSpeedMps = lastSpeedMps,
            maxSpeedMps = maxSpeedMps,
            avgSpeedMps = avg,
            ascentMeters = ascentMeters,
            lastAccuracyMeters = last?.accuracyMeters,
        )
    }
}

/**
 * 速度滑动均值。
 *
 * 只为着色服务：GPS 报的速度逐点抖动很大，直接映射色级会在线上刷出细条纹。
 * 窗口取 3（2 秒采样约 6 秒）——再长就会把真实的加减速抹平。
 */
class SpeedSmoother(private val window: Int = 3) {

    private val values = ArrayDeque<Double>()

    fun add(valueKmh: Double): Double {
        values.addLast(valueKmh)
        while (values.size > window) values.removeFirst()
        return values.average()
    }

    fun reset() = values.clear()
}
