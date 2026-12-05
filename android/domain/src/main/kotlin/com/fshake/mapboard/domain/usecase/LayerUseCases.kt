package com.fshake.mapboard.domain.usecase

import com.fshake.mapboard.domain.model.LayerGroups
import com.fshake.mapboard.domain.model.LayerId
import com.fshake.mapboard.domain.model.ProjectState
import com.fshake.mapboard.domain.repo.MapRepository

/**
 * 切单个图层的可见性：状态与地图两边都要改。
 *
 * 先改地图再返回新状态，保证界面上的开关与画面对得上（地图操作是同步的，不会失败）。
 */
class SetLayerVisibilityUseCase(
    private val mapRepository: MapRepository,
) {
    fun run(state: ProjectState, id: LayerId, visible: Boolean): ProjectState {
        if (state.layers.none { it.id == id }) {
            return state
        }
        mapRepository.setLayerVisible(id, visible)
        return state.copy(layers = state.layers.map { if (it.id == id) it.copy(visible = visible) else it })
    }
}

/**
 * 点组头：全可见 → 全隐藏，其余 → 全可见（与现版一致）。
 */
class SetGroupVisibilityUseCase(
    private val mapRepository: MapRepository,
) {
    fun run(state: ProjectState, groupName: String): ProjectState {
        val groups = LayerGroups.build(state.layers, emptySet())
        val group = groups.firstOrNull { it.name == groupName } ?: return state
        val target = LayerGroups.targetVisibility(group.visibility)
        val ids = group.layers.map { it.id }.toSet()
        ids.forEach { mapRepository.setLayerVisible(it, target) }
        return state.copy(
            layers = state.layers.map { if (it.id in ids) it.copy(visible = target) else it },
        )
    }
}

/**
 * 缩放到某个图层或全部可见图层。
 *
 * [layerId] 为 null 表示“全部”：可见图层并集；没有可见图层时返回 false 由界面提示。
 */
class ZoomToLayersUseCase(
    private val mapRepository: MapRepository,
) {
    suspend fun run(layerId: LayerId?): Boolean = if (layerId == null) {
        mapRepository.zoomToVisibleLayers()
    } else {
        mapRepository.zoomToLayer(layerId)
    }
}
