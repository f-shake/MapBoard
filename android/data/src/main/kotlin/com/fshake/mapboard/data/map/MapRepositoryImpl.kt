package com.fshake.mapboard.data.map

import com.arcgismaps.mapping.ArcGISMap
import com.arcgismaps.toolkit.geoviewcompose.MapViewProxy
import com.fshake.mapboard.contract.layers.MapViewExtent
import com.fshake.mapboard.domain.model.LayerEntry
import com.fshake.mapboard.domain.model.LayerId
import com.fshake.mapboard.domain.model.ProjectState
import com.fshake.mapboard.domain.repo.IdentifyHit
import com.fshake.mapboard.domain.repo.MapRepository
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [MapRepository] 的实现：把领域调用转给 [MapRuntime]，并向 `:app` 暴露 MapView 需要的东西。
 *
 * 之所以要暴露 `arcGISMap` 与 [attachProxy]，是因为 Compose 的 `MapView` 必须拿到地图对象
 * 与代理实例；这两样离不开 Esri 类型，只能留在 `:app` 与 `:data` 的交界处。
 */
@Singleton
class MapRepositoryImpl @Inject constructor(
    private val runtime: MapRuntime,
) : MapRepository {

    val arcGISMap: ArcGISMap get() = runtime.arcGISMap

    fun attachProxy(proxy: MapViewProxy) {
        runtime.attachProxy(proxy)
    }

    /** 地图范围变化时由 Compose 侧回填，用于保存视点。 */
    fun updateViewpoint(extent: MapViewExtent?) {
        runtime.updateViewpoint(extent)
    }

    /** 比例尺回填，缩放按钮按它算目标比例尺。 */
    fun updateScale(scale: Double) {
        runtime.updateScale(scale)
    }

    override suspend fun loadLayers(state: ProjectState): List<LayerEntry> = runtime.loadLayers(state)

    override fun setLayerVisible(id: LayerId, visible: Boolean) {
        runtime.setVisible(id, visible)
    }

    override suspend fun zoomToLayer(id: LayerId): Boolean = runtime.zoomToLayer(id)

    override suspend fun zoomToVisibleLayers(): Boolean = runtime.zoomToVisibleLayers()

    override suspend fun zoomToViewpoint(extent: MapViewExtent): Boolean = runtime.zoomToViewpoint(extent)

    override suspend fun zoomBy(factor: Double): Boolean = runtime.zoomBy(factor)

    override fun setMaxScale(value: Double) {
        runtime.setMaxScale(value)
    }

    override suspend fun identify(xDp: Float, yDp: Float): IdentifyHit? = runtime.identify(xDp, yDp)

    override suspend fun selectFeature(layerId: LayerId, objectId: Long): Boolean =
        runtime.selectFeature(layerId, objectId)

    override fun clearSelection() {
        runtime.clearSelection()
    }

    override suspend fun currentViewpoint(): MapViewExtent? = runtime.currentViewpoint()

    override fun clear() {
        runtime.clearLayers()
    }
}
