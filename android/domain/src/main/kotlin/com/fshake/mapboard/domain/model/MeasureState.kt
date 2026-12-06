package com.fshake.mapboard.domain.model

/**
 * 量算模式。
 *
 * 三种模式共用同一套“点地图加点 → 卡片显示结果 → 再点一次测量结束”的流程，
 * 所以放在同一个枚举里，而不是各做一个入口。
 */
enum class MeasureMode {
    /** 折线长度。 */
    LENGTH,

    /** 面积（顺带给出周长）。 */
    AREA,

    /** 单点的经纬度：点哪儿看哪儿，不累计。 */
    COORDINATE,
}

/**
 * 测量（量算）的当前状态。
 *
 * [pointCount] 是用户已经点下的点数；[lengthMeters] 是折线长度（长度模式）或周长（面积模式，
 * 此时按闭合环算），[areaSquareMeters] 只在面积模式下有意义；[coordinate] 只在经纬度模式下
 * 有值，是最后点下的那个点。
 *
 * 界面据此显示一张小卡片；null 表示没有在测量。
 */
data class MeasureState(
    val mode: MeasureMode,
    val pointCount: Int,
    val lengthMeters: Double,
    val areaSquareMeters: Double,
    val coordinate: GeoPoint? = null,
) {
    /** 面积模式：界面据此决定是显示“平方米”还是“米”，以及是否画闭合环。 */
    val isArea: Boolean get() = mode == MeasureMode.AREA

    /** 经纬度模式：不累计点数，卡片只显示一个坐标。 */
    val isCoordinate: Boolean get() = mode == MeasureMode.COORDINATE
}
