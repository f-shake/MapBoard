package com.fshake.mapboard.domain.model

/**
 * 测量（量算）的当前状态。
 *
 * [pointCount] 是用户已经点下的点数；[lengthMeters] 是折线长度（长度模式）或周长（面积模式，
 * 此时按闭合环算），[areaSquareMeters] 只在面积模式下有意义。
 *
 * 界面据此显示一张小卡片；null 表示没有在测量。
 */
data class MeasureState(
    val isArea: Boolean,
    val pointCount: Int,
    val lengthMeters: Double,
    val areaSquareMeters: Double,
)
