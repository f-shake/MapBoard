package com.fshake.mapboard.domain.model

import com.fshake.mapboard.contract.layers.LayerInfo

/**
 * 一个图层在界面上的完整状态：元数据 + 合并了本地偏好的可见性 + 可用性。
 *
 * [info] 是契约层的不可变对象，原样保留 `layers.json` 里的全部字段；
 * 可见性单独放在 [visible]，因为它是“本地偏好优先”的结果，不是 JSON 里的值。
 */
data class LayerEntry(
    val id: LayerId,
    val info: LayerInfo,
    val visible: Boolean,
    val availability: LayerAvailability = LayerAvailability.Available,
) {
    /** 显示名：`layers.json` 的 `Name` 缺省时退回表名，保证界面上永远有字。 */
    val displayName: String get() = info.name?.takeIf { it.isNotBlank() } ?: id.value
}
