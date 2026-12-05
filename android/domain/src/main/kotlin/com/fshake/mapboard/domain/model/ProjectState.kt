package com.fshake.mapboard.domain.model

import com.fshake.mapboard.contract.layers.LayersWarning
import com.fshake.mapboard.contract.layers.MapViewExtent

/**
 * 当前工程的完整状态。
 *
 * 图层顺序与 `layers.json` 一致（索引 0 是最上层）；[selectedIndex] 是“上次选中的图层”，
 * -1 表示不选中。可见性在这里已经是“偏好合并后”的结果，界面不需要再查偏好。
 */
data class ProjectState(
    val packageName: String?,
    val layers: List<LayerEntry> = emptyList(),
    val selectedIndex: Int = -1,
    val viewpoint: MapViewExtent? = null,
    val warnings: List<LayersWarning> = emptyList(),
    val source: ProjectSource = ProjectSource.None,
) {
    val hasProject: Boolean get() = packageName != null

    val visibleCount: Int get() = layers.count { it.visible }

    val unavailableCount: Int get() = layers.count { it.availability != LayerAvailability.Available }

    /** 未加载的图层名，按图层顺序，用于聚合提示。 */
    val unavailableNames: List<String>
        get() = layers.filter { it.availability != LayerAvailability.Available }.map { it.displayName }

    companion object {
        val NONE: ProjectState = ProjectState(packageName = null)
    }
}

/** 这份状态从哪来：刚导入的工程、启动时恢复的工程，或还没有工程。 */
enum class ProjectSource {
    None,
    Imported,
    Restored,
}
