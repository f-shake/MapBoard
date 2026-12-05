package com.fshake.mapboard.domain.model

/**
 * 图层在设备上的可用状态。
 *
 * [MissingTable] 与 [LoadFailed] 都是“图层行还在、但画不出来”：
 * 前者是 geodatabase 里找不到同名表，后者是表加载报错或超时。
 */
sealed interface LayerAvailability {
    data object Available : LayerAvailability

    /** geodatabase 里没有这个 `SourceName` 对应的表。 */
    data object MissingTable : LayerAvailability

    /** 表存在但加载失败（含 5 秒超时）。 */
    data class LoadFailed(val message: String) : LayerAvailability
}
