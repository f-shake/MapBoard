package com.fshake.mapboard.domain.model

import java.time.Instant

/**
 * 气压计的一条读数。
 *
 * 只保留绝对气压与时刻，不算高差：高差要相对“本会话第一个有气压的点”，基准属于会话，
 * 不属于传感器，所以由仓储在组装 [BarometerState] 时补上。
 */
data class BarometerReading(
    val pressureHpa: Double,
    val timeUtc: Instant,
)

/**
 * 界面要显示的气压两项。
 *
 * 与 [BarometerReading] 分开：读数只来自传感器，而 [deltaMeters] 是相对基准算出来的，
 * 两者生命周期不同（传感器活着就一直有读数，高差要等第一个落库点才有基准）。
 */
data class BarometerState(
    val pressureHpa: Double,
    val deltaMeters: Double,
    val timeUtc: Instant,
)
