package com.fshake.mapboard.domain.map

import com.fshake.mapboard.contract.layers.MapViewExtent

/**
 * 多个范围的外包（“全部”缩放用）。
 *
 * 只做纯算术：投影、加载状态、Esri 句柄都在 `:data`，这里能被单测钉死。
 *
 * 为什么要有 [MAX_SPAN_METERS]：一个坏范围（未加载的表、坐标为度的表被当成米）
 * 会把并集撑到“两万公里”，用户看到的是“点了全部，地图跑到世界范围”。
 * 这类值不能悄悄参与计算，要被摘出来交给调用方记日志。
 */
object ExtentUnion {

    /**
     * 单个范围的最大跨度（米）。
     *
     * Web Mercator 的世界宽度约 4.0e7 米，一个图层不可能横跨 5,000 公里——
     * 宁波这种地级市的样本里最大也就 10 万米量级。
     */
    const val MAX_SPAN_METERS: Double = 5_000_000.0

    /** Web Mercator 的半周长（米），再留 5% 余量给不同实现。 */
    private const val MAX_ABS_COORDINATE: Double = 20_037_508.0 * 1.05

    /** 并集结果：能用的范围，以及被判定为坏值而丢掉的。 */
    data class Result(
        val extent: MapViewExtent?,
        val dropped: List<MapViewExtent>,
    )

    fun union(extents: List<MapViewExtent?>): Result {
        val dropped = ArrayList<MapViewExtent>()
        var xmin = Double.POSITIVE_INFINITY
        var ymin = Double.POSITIVE_INFINITY
        var xmax = Double.NEGATIVE_INFINITY
        var ymax = Double.NEGATIVE_INFINITY
        var first: MapViewExtent? = null
        for (extent in extents) {
            if (extent == null) {
                continue
            }
            if (!isPlausible(extent)) {
                dropped += extent
                continue
            }
            if (first == null) {
                first = extent
            }
            xmin = minOf(xmin, extent.xmin)
            ymin = minOf(ymin, extent.ymin)
            xmax = maxOf(xmax, extent.xmax)
            ymax = maxOf(ymax, extent.ymax)
        }
        val base = first ?: return Result(null, dropped)
        return Result(
            MapViewExtent(
                xmin = xmin,
                ymin = ymin,
                xmax = xmax,
                ymax = ymax,
                wkid = base.wkid,
                latestWkid = base.latestWkid,
            ),
            dropped,
        )
    }

    /** 覆盖世界范围、坐标越界、反向或非有限值的范围都算坏值。 */
    fun isPlausible(extent: MapViewExtent): Boolean {
        val values = doubleArrayOf(extent.xmin, extent.ymin, extent.xmax, extent.ymax)
        if (values.any { !it.isFinite() }) {
            return false
        }
        if (extent.xmax < extent.xmin || extent.ymax < extent.ymin) {
            return false
        }
        if (extent.xmax - extent.xmin > MAX_SPAN_METERS || extent.ymax - extent.ymin > MAX_SPAN_METERS) {
            return false
        }
        return values.all { kotlin.math.abs(it) <= MAX_ABS_COORDINATE }
    }
}
