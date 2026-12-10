package com.fshake.mapboard.domain.usecase

import com.fshake.mapboard.contract.layers.MapViewExtent
import com.fshake.mapboard.domain.model.GeoPoint
import com.fshake.mapboard.domain.model.LayerEntry
import com.fshake.mapboard.domain.model.LayerId
import com.fshake.mapboard.domain.model.ProjectState
import com.fshake.mapboard.domain.repo.FollowMode
import com.fshake.mapboard.domain.repo.IdentifyHit
import com.fshake.mapboard.domain.repo.MapRepository
import com.fshake.mapboard.domain.repo.TrackHit
import com.fshake.mapboard.contract.layers.LayerInfo
import kotlinx.coroutines.flow.MutableStateFlow

/** 记录调用、返回固定结果的测试替身。 */
class FakeMapRepository : MapRepository {
    val visibleCalls = mutableListOf<Pair<String, Boolean>>()
    val orderCalls = mutableListOf<List<LayerId>>()
    val colorCalls = mutableListOf<Triple<String, Int, String?>>()
    val labelCalls = mutableListOf<String>()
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
    val shownTrackIds = mutableListOf<String>()
    val appendedPoints = mutableListOf<Pair<GeoPoint, Int>>()
    val appendedSegments = mutableListOf<Boolean>()
    val appendedTrackIds = mutableListOf<String>()
    var clearTrackCalls = 0

    /** 被清掉的轨迹 id：多条轨迹同时显示时，“清 A 不能顺手清 B”要靠它断言。 */
    val clearedTrackIds = mutableListOf<String>()
    var clearTracksCalls = 0

    override suspend fun loadLayers(state: ProjectState): List<LayerEntry> = layersResult

    override fun setLayerVisible(id: LayerId, visible: Boolean) {
        visibleCalls += id.value to visible
    }

    override suspend fun applyLayerOrder(ids: List<LayerId>) {
        orderCalls += listOf(ids)
    }

    override fun setSymbolColor(id: LayerId, argb: Int, key: String?) {
        colorCalls += Triple(id.value, argb, key)
    }

    override fun setLabels(id: LayerId, enabled: Boolean, field: String?, fontSize: Double?) {
        labelCalls += id.value
    }

    override fun layerInfo(id: LayerId): com.fshake.mapboard.contract.layers.LayerInfo? = null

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

    /** 点轨迹：默认“没点中”，需要时由用例设 [trackHit]。 */
    var trackHit: TrackHit? = null

    override suspend fun identifyTrack(xDp: Float, yDp: Float): TrackHit? = trackHit

    /** 定位到某个要素：默认返回一个固定摘要，需要时由用例设 [locateHit]。 */
    var locateHit: IdentifyHit? = null

    override suspend fun locateFeature(layerId: LayerId, objectId: Long): IdentifyHit? = locateHit

    /** 查询要素：记下条件，返回预设的命中数。 */
    val selectFeaturesCalls = mutableListOf<Pair<String, String?>>()
    var selectFeaturesCount: Int = 0

    override suspend fun selectFeatures(layerId: LayerId, where: String?): Int {
        selectFeaturesCalls += layerId.value to where
        return selectFeaturesCount
    }

    /** 删除图层的调用记录与返回值。 */
    val removedLayers = mutableListOf<String>()
    var removeLayerResult: Boolean = true

    override suspend fun removeLayer(id: LayerId): Boolean {
        removedLayers += id.value
        return removeLayerResult
    }

    override fun clearSelection() = Unit

    override suspend fun currentViewpoint(): MapViewExtent? = viewpoint

    override suspend fun showTrack(
        trackId: String,
        points: List<GeoPoint>,
        levels: List<Int>,
        segmentStarts: List<Boolean>,
        fit: Boolean,
    ): Boolean {
        shownTrackIds += trackId
        shownTracks += points to levels
        shownSegmentStarts += segmentStarts
        return true
    }

    override suspend fun appendTrackPoint(
        trackId: String,
        point: GeoPoint,
        level: Int,
        newSegment: Boolean,
    ) {
        appendedTrackIds += trackId
        appendedPoints += point to level
        appendedSegments += newSegment
    }

    override suspend fun highlightTrackPoint(trackId: String, pointIndex: Int): Boolean = true

    override suspend fun clearTrackPointHighlight() = Unit

    override suspend fun clearTrack(trackId: String) {
        clearTrackCalls += 1
        clearedTrackIds += trackId
    }

    override suspend fun clearTracks() {
        clearTracksCalls += 1
    }

    override val followEnabled = MutableStateFlow(false)

    /** 定位模式切换的记录，便于断言长按菜单真的传到了地图侧。 */
    var lastFollowMode: FollowMode = FollowMode.OFF

    /**
     * 与真实实现对齐：`setFollowMode` 会推进 SDK 的 autoPanMode，而 `followEnabled` 读的就是它。
     *
     * 早先这里只记 `lastFollowMode`、`followEnabled` 永远为 false，于是任何靠这个 fake 断言
     * “点过定位之后在跟随”的用例都必然失败（或反过来必然通过），契约是假的。
     */
    override fun setFollowMode(mode: FollowMode) {
        lastFollowMode = mode
        followEnabled.value = mode != FollowMode.OFF
    }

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



