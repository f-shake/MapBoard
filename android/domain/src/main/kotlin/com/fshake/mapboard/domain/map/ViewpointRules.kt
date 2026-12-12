package com.fshake.mapboard.domain.map

import com.fshake.mapboard.contract.layers.MapViewExtent
import kotlin.math.max

/**
 * 视点（`MapViewExtent`）的可用性判定：能不能恢复、属于哪个坐标系。
 *
 * 为什么需要它（2026-12-12 小米14 实测）：工程文件里的视点可能是一份退化值（四个数全是 0），
 * 也可能写在 WGS84 度里（桌面端导出或旧版本留下的）。原实现照单全收，还一律当成
 * Web Mercator 米——于是地图会停在零经度零纬度（或离原点一百多米），整屏只有
 * “Map data not yet available”，蓝点在几千公里外。
 *
 * 本类只做纯算术与枚举判断，能在 JVM 单测里钉死；Esri 的投影调用留在 `:data`。
 */
object ViewpointRules {

    /** 可用视点的最小跨度（米）。0 跨度是布局前/兜底值，不是人看过的位置。 */
    const val MIN_SPAN_METERS: Double = 1.0

    /** 一度纬度约 111.32 km：WGS84 视点的跨度要按度数比，不能拿“米”的阈值直接比。 */
    private const val METERS_PER_DEGREE: Double = 111_320.0

    /** Esri 的 102100 与 EPSG 的 3857 是同一套 Web Mercator。 */
    private val WEB_MERCATOR_WKIDS = setOf(102100, 3857)

    private const val WGS84_WKID = 4326

    /** 视点的坐标系。 */
    enum class Crs {
        /** Web Mercator（米），地图自己的坐标系。 */
        WEB_MERCATOR,

        /** WGS84 经纬度（度），恢复前必须先投影。 */
        WGS84,

        /** 认不出的坐标系：不猜，跳过这条视点。 */
        UNKNOWN,
    }

    /**
     * 读出视点的坐标系；`wkid` 优先，读不到再看 `latestWkid`。
     *
     * 认不出的坐标系不猜（例如 CGCS2000 的 4490）：把度当米会直接落到原点附近，
     * 比起“停在原点”，宁可让地图停在默认范围并记一条日志。
     */
    fun crsOf(extent: MapViewExtent): Crs {
        for (wkid in listOfNotNull(extent.wkid, extent.latestWkid)) {
            if (wkid in WEB_MERCATOR_WKIDS) {
                return Crs.WEB_MERCATOR
            }
            if (wkid == WGS84_WKID) {
                return Crs.WGS84
            }
        }
        return Crs.UNKNOWN
    }

    /**
     * 退化视点：非有限、反向，或两个方向的跨度都小于 [MIN_SPAN_METERS]（WGS84 按度数折算）。
     *
     * 退化视点不是“用户看过的位置”——它是布局前的空值或某次坏写入。它既不进视点记忆，
     * 也不该被恢复。
     */
    fun isDegenerate(extent: MapViewExtent): Boolean {
        val values = doubleArrayOf(extent.xmin, extent.ymin, extent.xmax, extent.ymax)
        if (values.any { !it.isFinite() }) {
            return true
        }
        if (extent.xmax < extent.xmin || extent.ymax < extent.ymin) {
            return true
        }
        val span = max(extent.xmax - extent.xmin, extent.ymax - extent.ymin)
        return span < minimumSpanFor(crsOf(extent))
    }

    /**
     * 能安全交给地图：坐标系认得出、不是退化值。
     *
     * **不排除“整个世界”**：用户可能真的缩到过世界范围，那是合法视点（Q1）。恢复窗口里
     * “不把世界范围当首帧”是另一条规则，在 `ViewpointMemory` 里，不要混到这里。
     */
    fun isProjectable(extent: MapViewExtent): Boolean =
        crsOf(extent) != Crs.UNKNOWN && !isDegenerate(extent)

    private fun minimumSpanFor(crs: Crs): Double = when (crs) {
        Crs.WGS84 -> MIN_SPAN_METERS / METERS_PER_DEGREE
        else -> MIN_SPAN_METERS
    }
}
