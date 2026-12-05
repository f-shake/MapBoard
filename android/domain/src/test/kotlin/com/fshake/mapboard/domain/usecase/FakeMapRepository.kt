package com.fshake.mapboard.domain.usecase

import com.fshake.mapboard.contract.layers.MapViewExtent
import com.fshake.mapboard.domain.model.GeoPoint
import com.fshake.mapboard.domain.model.LayerEntry
import com.fshake.mapboard.domain.model.LayerId
import com.fshake.mapboard.domain.model.ProjectState
import com.fshake.mapboard.domain.repo.IdentifyHit
import com.fshake.mapboard.domain.repo.MapRepository
import com.fshake.mapboard.contract.layers.LayerInfo
import kotlinx.coroutines.flow.MutableStateFlow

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

    /** 轨迹叠加：记下调用参数，便于用例断言“画了什么”。 */
    val shownTracks = mutableListOf<Pair<List<GeoPoint>, List<Int>>>()
    val shownSegmentStarts = mutableListOf<List<Boolean>>()
    val appendedPoints = mutableListOf<Pair<GeoPoint, Int>>()
    val appendedSegments = mutableListOf<Boolean>()
    var clearTrackCalls = 0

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

    override suspend fun showTrack(
        points: List<GeoPoint>,
        levels: List<Int>,
        segmentStarts: List<Boolean>,
    ): Boolean {
        shownTracks += points to levels
        shownSegmentStarts += segmentStarts
        return true
    }

    override suspend fun appendTrackPoint(point: GeoPoint, level: Int, newSegment: Boolean) {
        appendedPoints += point to level
        appendedSegments += newSegment
    }

    override suspend fun clearTrack() {
        clearTrackCalls += 1
    }

    override val followEnabled = MutableStateFlow(false)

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
