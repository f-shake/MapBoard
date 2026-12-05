package com.fshake.mapboard.domain.prefs

import com.fshake.mapboard.contract.layers.MapViewExtent
import com.fshake.mapboard.domain.model.LayerGroups

/**
 * 移动端偏好：与 `layers.json` 解耦的那一份状态。
 *
 * 键是 `SourceName`（`T{guid}`，即 geodatabase 表名）——只要图层还在就稳定，
 * 所以桌面重新导出、推新包之后，平板上“哪些图层开着”能按图层恢复，而不是被新包冲掉。
 * 工程里已经消失的键不清理（体积可忽略），同名图层回来时还能恢复。
 */
data class LayerPrefs(
    /** `SourceName` → 是否可见。 */
    val layers: Map<String, Boolean> = emptyMap(),
    val expandedGroups: Set<String> = setOf(LayerGroups.UNGROUPED),
    val viewpoint: MapViewExtent? = null,
    val selectedIndex: Int = -1,
    /** 比 [selectedIndex] 更稳的兜底：换包后顺序可能变，按 id 找更可靠。 */
    val selectedLayerId: String? = null,
) {
    companion object {
        val EMPTY: LayerPrefs = LayerPrefs()
    }
}
