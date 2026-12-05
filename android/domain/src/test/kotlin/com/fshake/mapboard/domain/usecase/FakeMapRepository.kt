package com.fshake.mapboard.domain.usecase

import com.fshake.mapboard.contract.layers.MapViewExtent
import com.fshake.mapboard.domain.model.LayerEntry
import com.fshake.mapboard.domain.model.LayerId
import com.fshake.mapboard.domain.model.ProjectState
import com.fshake.mapboard.domain.repo.IdentifyHit
import com.fshake.mapboard.domain.repo.MapRepository
import com.fshake.mapboard.contract.layers.LayerInfo

/** 记录调用、返回固定结果的测试替身。 */
class FakeMapRepository : MapRepository {
    val visibleCalls = mutableListOf<Pair<String, Boolean>>()
    val zoomLayerCalls = mutableListOf<String>()
    val zoomByCalls = mutableListOf<Double>()
    val maxScaleCalls = mutableListOf<Double>()
    var zoomVisibleCalls = 0
    var viewpoint: MapViewExtent? = null
    var layersResult: List<LayerEntry> = emptyList()
    var layerExtent: MapViewExtent? = MapViewExtent(0.0, 0.0, 1.0, 1.0, 102100, null)
    var identifyHit: IdentifyHit? = null

    override suspend fun loadLayers(state: ProjectState): List<LayerEntry> = layersResult

    override fun setLayerVisible(id: LayerId, visible: Boolean) {
        visibleCalls += id.value to visible
    }

    override suspend fun zoomToLayer(id: LayerId): Boolean {
        zoomLayerCalls += id.value
        return true
    }

    override suspend fun zoomToVisibleLayers(): Boolean {
        zoomVisibleCalls++
        return true
    }

    override suspend fun zoomToViewpoint(extent: MapViewExtent): Boolean = true

    override suspend fun zoomBy(factor: Double): Boolean {
        zoomByCalls += factor
        return true
    }

    override suspend fun identify(xDp: Float, yDp: Float): IdentifyHit? = identifyHit

    override suspend fun selectFeature(layerId: LayerId, objectId: Long): Boolean = true

    override fun clearSelection() = Unit

    override suspend fun currentViewpoint(): MapViewExtent? = viewpoint

    override fun setMaxScale(value: Double) {
        maxScaleCalls += value
    }

    override fun clear() = Unit
}

internal fun testEntry(id: String, visible: Boolean, group: String? = null) = LayerEntry(
    id = LayerId(id),
    info = LayerInfo(sourceName = id, name = id, group = group),
    visible = visible,
)
