package com.fshake.mapboard.data.map

import android.os.SystemClock
import com.arcgismaps.Color
import com.arcgismaps.data.Feature
import com.arcgismaps.data.Geodatabase
import com.arcgismaps.data.QueryParameters
import com.arcgismaps.geometry.Envelope
import com.arcgismaps.geometry.GeometryEngine
import com.arcgismaps.geometry.Point
import com.arcgismaps.geometry.PolylineBuilder
import com.arcgismaps.geometry.SpatialReference
import com.arcgismaps.location.LocationDataSource
import com.arcgismaps.location.LocationDataSourceStatus
import com.arcgismaps.location.LocationDisplayAutoPanMode
import com.arcgismaps.mapping.ArcGISMap
import com.arcgismaps.mapping.layers.FeatureLayer
import com.arcgismaps.mapping.layers.Layer
import com.arcgismaps.mapping.symbology.SimpleLineSymbol
import com.arcgismaps.mapping.symbology.SimpleLineSymbolStyle
import com.arcgismaps.mapping.view.DoubleXY
import com.arcgismaps.mapping.view.Graphic
import com.arcgismaps.mapping.view.GraphicsOverlay
import com.arcgismaps.mapping.view.LocationDisplay
import com.arcgismaps.toolkit.geoviewcompose.MapViewProxy
import androidx.compose.ui.unit.Dp
import com.fshake.mapboard.contract.layers.MapViewExtent
import com.fshake.mapboard.data.project.ProjectPaths
import com.fshake.mapboard.domain.attribute.AttributeFieldResolver
import com.fshake.mapboard.domain.attribute.AttributeValueFormatter
import com.fshake.mapboard.domain.attribute.TableField
import com.fshake.mapboard.domain.model.AttributeFieldType
import com.fshake.mapboard.domain.model.GeoPoint
import com.fshake.mapboard.domain.model.GeometryKind
import com.fshake.mapboard.domain.model.LayerAvailability
import com.fshake.mapboard.domain.model.LayerEntry
import com.fshake.mapboard.domain.model.LayerId
import com.fshake.mapboard.domain.map.ExtentUnion
import com.fshake.mapboard.domain.model.ProjectState
import com.fshake.mapboard.domain.repo.IdentifyHit
import com.fshake.mapboard.domain.style.LabelPlanner
import com.fshake.mapboard.domain.style.RendererPlanner
import com.fshake.mapboard.domain.style.SymbolPlanner
import com.fshake.mapboard.domain.track.RunBoundary
import com.fshake.mapboard.domain.track.TrackPalette
import com.fshake.mapboard.domain.track.TrackRunPlan
import com.arcgismaps.data.Field
import com.arcgismaps.data.FieldType
import com.arcgismaps.mapping.view.IdentifyLayerResult
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import timber.log.Timber

/**
 * Esri 那一侧的运行时：打开 geodatabase、建图层、套样式、缩放、点选、轨迹叠加与蓝点。
 *
 * 对外不暴露任何 Esri 类型（除了给 `:app` 的 MapView 用的 [arcGISMap]、[attachProxy]、
 * [trackOverlays] 与 [attachLocationDisplay]），领域层只看到 [LayerEntry]、[IdentifyHit]
 * 与 [GeoPoint]。
 *
 * 只加载可见图层的表：27 层里默认只有 2 层可见，其余等开关打开时再 load（见 [setVisible]）。
 *
 * **线程**：本类所有方法都直接操作 Esri 对象，必须在主线程调用（与 A2 起的口径一致）。
 * `:data` 的仓储层负责把调用切到主线程，不要从后台线程直接进来。
 */
@Singleton
class MapRuntime @Inject constructor(
    private val paths: ProjectPaths,
    private val styleFactory: EsriStyleFactory,
) {

    val arcGISMap: ArcGISMap = ArcGISMap(SpatialReference.webMercator())

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var proxy: MapViewProxy? = null
    private var pendingExtent: MapViewExtent? = null
    private var geodatabase: Geodatabase? = null
    private var basemapLayer: Layer? = null
    private var lastViewpoint: MapViewExtent? = null

    /**
     * 定位显示（蓝点 + 精度圈 + 朝向箭头）。由 `:app` 在 Compose 里 `rememberLocationDisplay`
     * 出来再交进来，[setFollowEnabled] 也作用在它上面。
     */
    private var locationDisplay: LocationDisplay? = null

    /** 观察 [locationDisplay] 的 autoPanMode：用户拖图时 SDK 会自己退回 Off，界面要跟上。 */
    private var followJob: Job? = null

    private val mutableFollowEnabled = MutableStateFlow(false)

    /** 跟随蓝点的真实状态（SDK 那一侧的口径），交给界面开关读回。 */
    val followEnabled: StateFlow<Boolean> = mutableFollowEnabled.asStateFlow()

    /**
     * 轨迹叠加层。名字固定 `track`：诊断与截图对比时按它认层。
     *
     * 200.8.3 的 `GraphicsOverlay` 挂在 GeoView（或 Compose 的 `MapView` 参数）上，
     * 不在地图上，所以这里持有实例、由 `:app` 把 [trackOverlays] 传进 `MapView`。
     */
    private val trackOverlay: GraphicsOverlay = GraphicsOverlay().apply { id = TRACK_OVERLAY_ID }

    /** 交给 Compose `MapView(graphicsOverlays = …)` 的叠加层列表（恒定一条，内容自己变）。 */
    val trackOverlays: List<GraphicsOverlay> = listOf(trackOverlay)

    /**
     * 折线几何的坐标系。
     *
     * 输入是经纬度，所以几何建在 WGS84 上、按（经度, 纬度）放点，投影交给渲染端——
     * 地图是 Web Mercator，若在 Web Mercator 的 builder 里塞 121.5 这样的度数，
     * 会被当成“121.5 米”，整条轨迹挤在原点附近。
     */
    private val trackSpatialReference: SpatialReference = SpatialReference.wgs84()

    /** 轨迹的全部点、色级与“分段起点”标记：只有超过段数上限要重新分段时才需要重放。 */
    private val trackPoints = ArrayList<GeoPoint>()
    private val trackLevels = ArrayList<Int>()
    private val trackBreaks = ArrayList<Boolean>()

    /** 已经建好的色级连续段，按时间顺序；一条折线一个 Graphic。 */
    private val trackRuns = ArrayList<TrackRun>()

    /** 当前（最后）一段；段内追加点，换色级时新建一段。 */
    private var trackRun: TrackRun? = null

    /**
     * 6 秒兜底重建的定时任务（见 [scheduleRebuild]）。
     *
     * 只在有新点进来时才判断节流不够用：点停下来之后最后几个点会一直留在 builder 里不显示。
     */
    private var trackRebuildJob: Job? = null

    /**
     * 色级归并倍数：1 = 原样，[COARSENED_LEVEL_DIVISOR] = 归并成 8 档。
     *
     * 只在段数超过 [MAX_TRACK_RUNS] 时从 1 变成 4，且只变一次（见 [coarsenLevelsIfNeeded]）。
     */
    private var trackLevelDivisor: Int = 1

    private val layers = LinkedHashMap<String, FeatureLayer>()
    private val metas = LinkedHashMap<String, LayerEntry>()
    private val loaded = HashSet<String>()

    fun attachProxy(value: MapViewProxy) {
        proxy = value
        // 恢复视点可能发生在 Compose 挂载之前：先记下，等代理就位再补一次
        pendingExtent?.let { extent ->
            pendingExtent = null
            scope.launch { zoomToViewpoint(extent) }
        }
    }

    /** 地图回调上来的当前范围，[currentViewpoint] 用它。 */
    fun updateViewpoint(extent: MapViewExtent?) {
        lastViewpoint = extent
    }

    suspend fun loadLayers(state: ProjectState): List<LayerEntry> {
        clearLayers()
        val database = File(paths.geodatabase.absolutePath)
        if (!database.isFile) {
            return state.layers.map { it.copy(availability = LayerAvailability.LoadFailed("找不到 layers.geodatabase")) }
        }
        val opened = Geodatabase(database.absolutePath)
        val loadedDb = opened.load()
        if (loadedDb.isFailure) {
            val message = loadedDb.exceptionOrNull()?.message ?: "数据库打不开"
            runCatching { opened.close() }
            return state.layers.map { it.copy(availability = LayerAvailability.LoadFailed(message)) }
        }
        geodatabase = opened

        val tables = opened.featureTables.associateBy { it.tableName }
        val result = ArrayList<LayerEntry>(state.layers.size)
        // operationalLayers 索引 0 是最下层：按 layers.json 的顺序逐个插到 0，最终顶层在末尾
        for (entry in state.layers) {
            val table = tables[entry.id.value]
            if (table == null) {
                result += entry.copy(availability = LayerAvailability.MissingTable)
                continue
            }
            val layer = FeatureLayer.createWithFeatureTable(table)
            layer.name = entry.displayName
            layer.id = entry.id.value
            layers[entry.id.value] = layer
            metas[entry.id.value] = entry
            arcGISMap.operationalLayers.add(0, layer)
            result += entry
        }

        for (entry in result) {
            val layer = layers[entry.id.value] ?: continue
            layer.isVisible = entry.visible
            if (entry.visible) {
                val failure = loadLayer(entry)
                if (failure != null) {
                    result[result.indexOf(entry)] = entry.copy(availability = failure)
                }
            }
        }
        return result
    }

    /** 开关图层：打开时如果表还没加载，立刻补一次加载。 */
    fun setVisible(id: LayerId, visible: Boolean) {
        val layer = layers[id.value] ?: return
        layer.isVisible = visible
        if (visible && id.value !in loaded) {
            val entry = metas[id.value] ?: return
            scope.launch {
                loadLayer(entry)
            }
        }
    }

    suspend fun zoomToLayer(id: LayerId): Boolean {
        val layer = layers[id.value] ?: return false
        if (id.value !in loaded) {
            ensureLoaded(id.value)
        }
        val extent = usableExtent(layer) ?: return false
        return proxy?.setViewpointGeometry(extent, DEFAULT_PADDING)?.isSuccess == true
    }

    /**
     * 缩放到所有可见图层的并集（“全部”按钮）。
     *
     * 每个图层的 `fullExtent` 都先记日志再参与计算：A2 阶段四出现过“全部”把视图拉到
     * 1:118,331,742（约两万公里宽）的现象，而肉眼无法判断是哪个图层的范围坏了。
     * 并集本身交给 `ExtentUnion`（纯函数、有单测），它会把覆盖世界范围的坏值摘出来。
     */
    suspend fun zoomToVisibleLayers(): Boolean {
        val extents = ArrayList<MapViewExtent?>(layers.size)
        for ((id, layer) in layers.entries) {
            if (!layer.isVisible) {
                continue
            }
            if (id !in loaded) {
                ensureLoaded(id)
            }
            val picked = usableExtent(layer, logId = id)
            extents += picked?.let {
                MapViewExtent(it.xMin, it.yMin, it.xMax, it.yMax, WEB_MERCATOR_WKID, 3857)
            }
        }
        val union = ExtentUnion.union(extents)
        union.dropped.forEach { Timber.w("全部缩放：丢弃异常范围 %s", describe(it)) }
        val extent = union.extent ?: return false
        val unionEnvelope = Envelope(
            extent.xmin,
            extent.ymin,
            extent.xmax,
            extent.ymax,
            spatialReference = SpatialReference.webMercator(),
        )
        return proxy?.setViewpointGeometry(unionEnvelope, DEFAULT_PADDING)?.isSuccess == true
    }

    /**
     * 图层可用的范围（已投影到 Web Mercator）。
     *
     * 先信元数据（表与图层的 extent），**但这份 geodatabase 的元数据不可信**：
     * A3 实测两个可见图层的 `fullExtent` 是 `-9.223372436854776E9,-9.223372436854776E9,121.849,29.983`（wkid 4326）——
     * 只有最大角是对的，最小角是哨兵值；投影之后就是“整个世界”，
     * 正是 A2 阶段四“全部”飞到 1:118,331,742 的根因。
     *
     * 所以元数据被 [ExtentUnion.isPlausible] 判为坏值时，退回让表自己算一遍
     * （`queryExtent`，基于真实要素）。这比“猜一个最小角”可靠，代价是每层一次查询。
     */
    private suspend fun usableExtent(layer: FeatureLayer, logId: String? = null): Envelope? {
        val tableExtent = runCatching { layer.featureTable?.extent }.getOrNull()
        val layerExtent = runCatching { layer.fullExtent }.getOrNull()
        for (candidate in listOf(tableExtent, layerExtent)) {
            val projected = toMapExtent(candidate) ?: continue
            if (isPlausible(projected)) {
                return projected
            }
        }
        val computed = toMapExtent(computedExtent(layer))
        if (logId != null) {
            val name = metas[logId]?.displayName ?: logId
            val count = queryOrNull { layer.featureTable?.queryFeatureCount(QueryParameters())?.getOrNull() }
            Timber.d(
                "全部缩放：%s（%s）要素数=%s 元数据范围不可用（表=%s 图层=%s），按要素计算=%s",
                logId,
                name,
                count,
                describe(toMapExtent(tableExtent)),
                describe(toMapExtent(layerExtent)),
                describe(computed),
            )
        }
        return computed?.takeIf { isPlausible(it) }
    }

    /** 让要素表按真实要素算一次范围；表没加载好或查询失败都返回 null。 */
    private suspend fun computedExtent(layer: FeatureLayer): Envelope? {
        val table = layer.featureTable ?: return null
        return queryOrNull { table.queryExtent(QueryParameters())?.getOrNull() }
    }

    /**
     * 挂起查询的兜底：失败返回 null，但**不能连取消一起吞掉**。
     *
     * `runCatching` 会把 `CancellationException` 也接住，于是“全部缩放到一半被取消”
     * 会变成“这一层查不到范围”，循环继续对剩余图层发查询、甚至继续对着已经被
     * `clear()` 掉的 geodatabase 句柄取数据。退出地图页、换工程、导入成功都会取消这一轮。
     * 同步属性读取（[usableExtent] 里那两个）没有挂起点，用 `runCatching` 没问题。
     */
    private suspend fun <T> queryOrNull(block: suspend () -> T?): T? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }

    private fun isPlausible(envelope: Envelope): Boolean = ExtentUnion.isPlausible(
        MapViewExtent(envelope.xMin, envelope.yMin, envelope.xMax, envelope.yMax, WEB_MERCATOR_WKID, 3857),
    )

    suspend fun zoomToViewpoint(extent: MapViewExtent): Boolean {
        val view = proxy ?: run {
            pendingExtent = extent
            return true
        }
        val envelope = Envelope(
            extent.xmin,
            extent.ymin,
            extent.xmax,
            extent.ymax,
            spatialReference = SpatialReference.webMercator(),
        )
        return view.setViewpointGeometry(envelope, DEFAULT_PADDING)?.isSuccess == true
    }

    /**
     * 点选。容差固定 10dp（与现版一致），每层最多 1 个结果；
     * 非面要素优先，同一优先档里取**离手指最近**的那个（叠压时不要按图层顺序瞎猜），
     * 选中前先清掉上一次的高亮。
     */
    suspend fun identify(xDp: Float, yDp: Float): IdentifyHit? {
        val view = proxy ?: return null
        val screen = DoubleXY(xDp.toDouble(), yDp.toDouble())
        val tapPoint = view.screenToLocationOrNull(screen)
        val results = view.identifyLayers(
            screenCoordinate = screen,
            tolerance = Dp(TOLERANCE_DP),
            returnPopupsOnly = false,
            maximumResults = 1,
        ).getOrNull() ?: return null
        val candidates = results.mapNotNull { result ->
            val layer = result.layerContent as? FeatureLayer ?: return@mapNotNull null
            val entry = metas[layer.id] ?: return@mapNotNull null
            if (!entry.info.interaction.canSelect) {
                return@mapNotNull null
            }
            val feature = result.geoElements.filterIsInstance<Feature>().firstOrNull() ?: return@mapNotNull null
            Triple(entry, layer, feature)
        }
        if (candidates.isEmpty()) {
            return null
        }
        val nonPolygon = candidates.filter {
            EsriGeometryKind.of(it.second.featureTable?.geometryType) != GeometryKind.POLYGON
        }
        val pool = if (nonPolygon.isEmpty()) candidates else nonPolygon
        val chosen = pool.minByOrNull { distanceToTapPoint(it.third, tapPoint) } ?: candidates.first()
        val (entry, layer, feature) = chosen
        val objectId = objectIdOf(feature, layer) ?: return null
        // 与 selectFeature() 保持一致：新选中之前先把上一个图层的选中清掉，
        // 否则点 A 再点 B 时 A 的高亮会留在图上，而摘要只显示 B
        clearSelection()
        layer.selectFeature(feature)
        return IdentifyHit(
            layerId = entry.id,
            objectId = objectId,
            title = entry.displayName,
            details = summaryOf(entry, feature),
        )
    }

    /**
     * 手指位置到要素几何的最近距离，用于在多个候选里挑最近的一个。
     *
     * 取不到几何或投影失败时返回一个很大的值，让这条候选排到最后（而不是抛出去）。
     */
    private fun distanceToTapPoint(feature: Feature, tap: Point?): Double {
        val geometry = feature.geometry ?: return Double.MAX_VALUE
        val target = tap ?: return Double.MAX_VALUE
        val layerReference = geometry.spatialReference ?: return Double.MAX_VALUE
        val targetInLayer = if (target.spatialReference?.wkid == layerReference.wkid) {
            target
        } else {
            GeometryEngine.projectOrNull(target, layerReference) ?: return Double.MAX_VALUE
        }
        return runCatching { GeometryEngine.nearestCoordinate(geometry, targetInLayer)?.distance }
            .getOrNull() ?: Double.MAX_VALUE
    }

    suspend fun selectFeature(layerId: LayerId, objectId: Long): Boolean {
        val layer = layers[layerId.value] ?: return false
        val table = layer.featureTable ?: return false
        if (layerId.value !in loaded) {
            ensureLoaded(layerId.value)
        }
        val params = QueryParameters().apply {
            objectIds.add(objectId)
            returnGeometry = true
        }
        val result = table.queryFeatures(params).getOrNull() ?: return false
        val feature = result.iterator().nextOrNull() ?: return false
        layer.clearSelection()
        layer.selectFeature(feature)
        return true
    }

    fun clearSelection() {
        layers.values.forEach { runCatching { it.clearSelection() } }
    }

    suspend fun featureExtent(layerId: LayerId, objectId: Long): MapViewExtent? {
        val layer = layers[layerId.value] ?: return null
        val table = layer.featureTable ?: return null
        val params = QueryParameters().apply {
            objectIds.add(objectId)
            returnGeometry = true
        }
        val feature = table.queryFeatures(params).getOrNull()?.iterator()?.nextOrNull() ?: return null
        val extent = toMapExtent(feature.geometry?.extent) ?: return null
        Timber.d("要素范围：%s：%s", layerId.value, "${extent.xMin},${extent.yMin},${extent.xMax},${extent.yMax}")
        return MapViewExtent(extent.xMin, extent.yMin, extent.xMax, extent.yMax, WEB_MERCATOR_WKID, 3857)
    }

    /**
     * 把任意坐标系的范围投影到地图坐标系（Web Mercator）。
     *
     * 样本里的 geodatabase 存的是 WGS84（经纬度），`layers.json` 的视点却是 Web Mercator；
     * 不投影就会把 121° 当成米，缩放到 1:5 那种离谱比例（实测踩过）。
     */
    private fun toMapExtent(envelope: Envelope?): Envelope? {
        if (envelope == null) {
            return null
        }
        val sr = envelope.spatialReference
        if (sr == null || sr.wkid == WEB_MERCATOR_WKID || sr.wkid == 3857) {
            return envelope
        }
        val projected = runCatching {
            GeometryEngine.projectOrNull(envelope, SpatialReference.webMercator())
        }.getOrNull()
        if (projected == null) {
            Timber.w("范围投影失败：wkid=%s", sr.wkid)
        }
        return projected
    }

    fun currentViewpoint(): MapViewExtent? = lastViewpoint

    /** 最近一次比例尺（地图回调上来），缩放按钮用它算目标比例尺。 */
    private var lastScale: Double = 0.0

    /** 缩放上限（1:? 的分母，越大越能放大）；0 表示不限制。 */
    @Volatile
    private var maxScale: Double = 0.0

    fun updateScale(scale: Double) {
        lastScale = scale
    }

    fun setMaxScale(value: Double) {
        maxScale = if (value.isFinite() && value > 0) value else 0.0
    }

    /**
     * 按倍数缩放：Esri 的 `setViewpointScale` 收的是“目标比例尺”，
     * 所以放大是当前比例尺除以倍数（数值越小越放大）。
     *
     * 目标比例尺小于 [maxScale] 时夹到 [maxScale]：200.8.3 的 `GeoModel`/`MapView`
     * 都没有可写的 maxScale，限制只能在这一层做。
     */
    suspend fun zoomBy(factor: Double): Boolean {
        if (!factor.isFinite() || factor <= 0 || lastScale <= 0) {
            return false
        }
        var target = lastScale / factor
        if (maxScale > 0 && target < maxScale) {
            target = maxScale
        }
        if (target == lastScale) {
            // 已经在上限上，再点放大不动
            return false
        }
        return proxy?.setViewpointScale(target)?.isSuccess == true
    }

    /**
     * 换底图。
     *
     * 底图瓦片层直接放进 `operationalLayers` 的最底层，而不是设到 `ArcGISMap.basemap`：
     * 后者的读取端是 `StateFlow`，在 Kotlin 里没有可写的属性；放进图层列表反而更好控制——
     * 换源只删一层、加一层，不动整张地图。
     */
    fun setBasemap(layer: Layer) {
        basemapLayer?.let { old -> runCatching { arcGISMap.operationalLayers.remove(old) } }
        basemapLayer = layer
        arcGISMap.operationalLayers.add(0, layer)
    }

    /** 供属性表用的表结构。 */
    fun tableFields(layerId: LayerId): List<TableField>? {
        val layer = layers[layerId.value] ?: return null
        val fields = layer.featureTable?.fields ?: return null
        return fields.map { field ->
            TableField(
                name = field.name,
                alias = field.alias,
                type = toAttributeType(field),
            )
        }
    }

    fun tableFor(layerId: LayerId) = layers[layerId.value]?.featureTable

    fun entries(): Map<String, LayerEntry> = metas

    fun clearLayers() {
        // 只摘掉要素图层，底图留着：导入/重新加载工程后底图不该闪一下再回来
        layers.values.forEach { layer -> runCatching { arcGISMap.operationalLayers.remove(layer) } }
        layers.clear()
        metas.clear()
        loaded.clear()
        runCatching { geodatabase?.close() }
        geodatabase = null
    }

    // ---- 轨迹叠加层 ----

    /**
     * 用一整条轨迹重建叠加层（历史轨迹、停止后定稿都走它），并缩放到这条轨迹的范围。
     *
     * [levels] 与 [points] 等长，每项是该点的速度色级（0 最慢 … 31 最快）。色级相同的
     * 相邻点连成一段、一段一条折线：Esri 的线符号是单色的，颜色只能靠拆成多条折线来表达。
     * 段数通常几十到几百，与点数无关；色级反复穿越时**不能**把一个色级的全部点连成一条，
     * 那会把轨迹连出并不存在的直线。
     *
     * [segmentStarts] 同样是逐点标记：为真的点开启了新分段（换了定位来源），与上一点之间
     * 不连线。规则本身在 [TrackRunPlan] 里，有 JVM 单测。
     *
     * 缩放（F11）放在这里而不是调用方：打开一条历史轨迹的唯一目的就是看它，
     * 谁算的点、谁就知道该看哪儿。
     *
     * 返回是否真的画出了东西：只有 1 个点时折线是退化几何、实际什么都不显示，
     * 所以也返回 false，让调用方可以提示“点太少”。
     */
    suspend fun showTrack(
        points: List<GeoPoint>,
        levels: List<Int>,
        segmentStarts: List<Boolean> = emptyList(),
    ): Boolean {
        clearTrackState()
        if (points.isEmpty()) {
            return false
        }
        points.forEachIndexed { index, point ->
            trackPoints += point
            // 色级缺失按最慢端处理：宁可颜色保守，也不要因为一条缺失的色级整条不画
            trackLevels += levels.getOrElse(index) { 0 }
            trackBreaks += segmentStarts.getOrElse(index) { false }
        }
        rebuildRuns()
        coarsenLevelsIfNeeded()
        fitToTrack(points)
        return trackRuns.any { it.pointCount >= 2 }
    }

    /**
     * 记录中追加一个点，叠加层随之延长（[level] 是它的色级）。
     *
     * 换色级时不是“只给新段加点”，而是让新旧两段**共享边界点**：新点先补进旧段末尾，
     * 新段再以上一个点开头。少这一步，4dp 的线在颜色交界处会留下一个像素级的缺口
     * （斜着走时看得见）。反过来，[newSegment] 为真时两段之间**不能**共享点——那是换了
     * 定位来源，两个坐标之间本来就不该有线。接法统一由 [TrackRunPlan.boundary] 决定。
     */
    suspend fun appendTrackPoint(point: GeoPoint, level: Int, newSegment: Boolean = false) {
        trackPoints += point
        trackLevels += level
        trackBreaks += newSegment
        val current = trackRun
        val target = effectiveLevel(level)
        when (TrackRunPlan.boundary(target, current?.level, newSegment)) {
            RunBoundary.BREAK -> {
                // 第一个点，或换了来源。上一段可能还有已 add 但没进几何的点（CONTINUE 分支按
                // 3 点 / 6 秒节流），先把它画出来收尾——否则兜底任务的身份校验已经不成立
                // （trackRun 换人了），那几个点就再也不会出现，线上比库里短一截。
                val now = SystemClock.elapsedRealtime()
                cancelPendingRebuild()
                current?.rebuild(now)
                trackRun = startRun(target).also { it.add(point) }
            }

            RunBoundary.SHARE_PREVIOUS -> {
                val now = SystemClock.elapsedRealtime()
                current?.add(point)
                // 段结束了：这一段的形状以后不会再变，强制重建一次，别把缺口留到下一次节流
                cancelPendingRebuild()
                current?.rebuild(now)
                val run = startRun(target)
                trackPoints.getOrNull(trackPoints.size - 2)?.let(run::add)
                run.add(point)
                run.rebuild(now)
                trackRun = run
                coarsenLevelsIfNeeded()
            }

            RunBoundary.CONTINUE -> {
                val now = SystemClock.elapsedRealtime()
                current?.add(point)
                if (current != null && needsRebuild(current, now)) {
                    cancelPendingRebuild()
                    current.rebuild(now)
                } else {
                    // 点可能就此停下来（记录结束、原地不动），兜底定时把最后几个点画出来
                    current?.let(::scheduleRebuild)
                }
            }
        }
    }

    /** 清掉轨迹叠加；不碰要素图层与底图（记录中导入地图包也不该把轨迹清掉，反之亦然）。 */
    fun clearTrack() {
        clearTrackState()
    }

    // ---- 定位显示 ----

    /**
     * 把 `:app` 建好的 [display] 接上 [dataSource]（由 `MapRepositoryImpl` 的桥提供）。
     *
     * 蓝点、精度圈、移动时的朝向箭头全部交给 Esri，不自己画：`LocationDisplay` 的
     * 刷新与地图渲染在同一帧里，自绘点会晚一拍。同一个 display 重复进来直接返回，
     * 避免重组时重复赋 `dataSource` 把定位源反复重启。
     */
    fun attachLocationDisplay(display: LocationDisplay, dataSource: LocationDataSource) {
        if (locationDisplay === display) {
            return
        }
        locationDisplay = display
        display.dataSource = dataSource
        display.showLocation = true
        display.showAccuracy = true
        display.useCourseSymbolOnMovement = true
        // autoPanMode 是只读的 StateFlow：订阅它才能知道 SDK 是否自己退出了跟随
        followJob?.cancel()
        followJob = scope.launch {
            display.autoPanMode.collect { mode ->
                mutableFollowEnabled.value = mode != LocationDisplayAutoPanMode.Off
            }
        }
        // 光把 dataSource 赋给已经启动的 display 不够：实测（2026-12-05 模拟器）蓝点一直不出现，
        // `display.mapLocation` 始终为 null，连「定位」都不动。原因是我们换数据源时 display 可能
        // 已经起来了，SDK 不会为“后换上的数据源”补一次 start。这里显式拉起来，并把状态与错误
        // 记进日志——蓝点这种“静默无效”的失败，没有日志根本查不出来。
        //
        // 三个内层收集器必须有句柄：换 display（Compose 重建）时它们要跟着停，否则每接一次
        // 就多三个永不取消的收集器挂在单例的 scope 上——日志重复刷、蓝点颗数重复计数。
        locationJobs.forEach { it.cancel() }
        locationJobs.clear()
        locationJobs += scope.launch {
            if (dataSource.status.value != LocationDataSourceStatus.Started) {
                val result = dataSource.start()
                Timber.i("蓝点数据源启动：%s", if (result.isSuccess) "成功" else "失败 ${result.exceptionOrNull()?.message}")
            }
            locationJobs += launch {
                dataSource.status.collect { status -> Timber.i("蓝点数据源状态：%s", status) }
            }
            locationJobs += launch {
                dataSource.error.collect { error ->
                    if (error != null) Timber.w(error, "蓝点数据源报错")
                }
            }
            locationJobs += launch {
                dataSource.locationChanged.collect { location ->
                    // 只在第一颗与每 30 颗记一行：蓝点每秒一颗，逐颗打日志会淹掉日志文件
                    blueDotFixes += 1
                    if (blueDotFixes == 1L || blueDotFixes % BLUE_DOT_LOG_EVERY == 0L) {
                        Timber.i("蓝点定位：第 %d 颗，x=%s y=%s", blueDotFixes, location.position?.x, location.position?.y)
                    }
                }
            }
        }
    }

    /** 蓝点累计收到的定位颗数（诊断日志用，B2 的判据之一）。 */
    private var blueDotFixes = 0L

    /** 跟 [locationDisplay] 绑定的收集器；换 display 时整批取消，见 [attachLocationDisplay]。 */
    private val locationJobs = mutableListOf<Job>()

    /**
     * 跟随开关：开 = 地图跟着蓝点平移（[LocationDisplayAutoPanMode.Recenter]），关 = 不跟。
     *
     * 用户手动拖地图时 SDK 会自己退回 `Off`，界面上的开关要读 `autoPanMode` 的 StateFlow
     * 跟上这个变化，不能只信自己记的状态。
     */
    fun setFollowEnabled(enabled: Boolean) {
        val display = locationDisplay ?: return
        display.setAutoPanMode(
            if (enabled) LocationDisplayAutoPanMode.Recenter else LocationDisplayAutoPanMode.Off,
        )
    }

    /**
     * “定位”按钮：把视点挪到蓝点，比例尺不变。
     *
     * 刻意不打开跟随：点一下只是想回来看自己在哪，之后还要看图层；持续跟随是抽屉里的开关。
     * 还没有蓝点（定位没出点）时返回 false，界面据此提示“正在获取位置”。
     */
    suspend fun centerOnLocation(): Boolean {
        val display = locationDisplay ?: return false
        val point = display.mapLocation ?: return false
        val scale = lastScale.takeIf { it > 0.0 }
        return proxy?.setViewpointCenter(point, scale)?.isSuccess == true
    }

    // ---- 内部 ----

    /**
     * 缩放到一条轨迹的范围（F11：打开一条历史轨迹要能立刻看见它）。
     *
     * 包围盒在 WGS84 上算，再经 [toMapExtent] 投到地图坐标系——与 [zoomToLayer] 同一条路，
     * 不赌 `setViewpointGeometry` 自己会不会投影。失败只记日志：缩放失败不该让轨迹画不出来。
     */
    private suspend fun fitToTrack(points: List<GeoPoint>) {
        if (points.size < 2) {
            // 一个点没有“范围”，缩放只会把地图顶到最大比例尺
            return
        }
        // 只按“点最多的那一段”算范围：跨来源的假点（模拟器上 fused 报的那两颗加州点）
        // 会把包围盒撑到整个地球，打开一条轨迹时地图一张开就是世界地图。分段规则本身在
        // TrackRunPlan 里，有单测。
        val fitRange = TrackRunPlan.segments(trackBreaks).maxByOrNull { it.last - it.first + 1 }
        val fitPoints = if (fitRange != null && fitRange.last > fitRange.first) {
            points.subList(fitRange.first, fitRange.last + 1)
        } else {
            points
        }
        var minLatitude = fitPoints[0].latitude
        var maxLatitude = minLatitude
        var minLongitude = fitPoints[0].longitude
        var maxLongitude = minLongitude
        for (index in 1 until fitPoints.size) {
            val point = fitPoints[index]
            if (point.latitude < minLatitude) minLatitude = point.latitude
            if (point.latitude > maxLatitude) maxLatitude = point.latitude
            if (point.longitude < minLongitude) minLongitude = point.longitude
            if (point.longitude > maxLongitude) maxLongitude = point.longitude
        }
        if (minLatitude == maxLatitude && minLongitude == maxLongitude) {
            // 点全部重合（原地停留录出来的轨迹）：零尺寸范围缩放没有意义
            return
        }
        val envelope = Envelope(
            minLongitude,
            minLatitude,
            maxLongitude,
            maxLatitude,
            spatialReference = SpatialReference.wgs84(),
        )
        val projected = toMapExtent(envelope)
        if (projected == null) {
            Timber.w("轨迹缩放失败：范围投影失败")
            return
        }
        val view = proxy
        if (view == null) {
            // 地图还没挂上（Compose 第一帧之前）：与 zoomToViewpoint 同一条兜底路径，
            // 记下范围，等 attachProxy 时补一次
            pendingExtent = MapViewExtent(
                projected.xMin,
                projected.yMin,
                projected.xMax,
                projected.yMax,
                WEB_MERCATOR_WKID,
                3857,
            )
            return
        }
        val result = try {
            view.setViewpointGeometry(projected, TRACK_FIT_PADDING)
        } catch (e: CancellationException) {
            // 地图页退出/换工程时取消这一轮，属于正常流程，不能当成缩放失败
            throw e
        } catch (e: Exception) {
            Timber.w(e, "轨迹缩放失败")
            return
        }
        if (!result.isSuccess) {
            Timber.w("轨迹缩放失败：%s", result.exceptionOrNull()?.message ?: "地图代理已失效")
        }
    }

    /**
     * 兜底重建：6 秒内没有新点也要把最后几个点画出来。
     *
     * 只在有新点进来时判断节流是不够的——记录停止、或者站在原地点不再来，最后 1~2 个点
     * 会一直留在 builder 里不显示，地图上看起来“线比库里的点短一截”。
     * 任务用 [trackRun] 的身份做校验：换段/清空之后旧任务自然什么都不做。
     */
    private fun scheduleRebuild(run: TrackRun) {
        cancelPendingRebuild()
        trackRebuildJob = scope.launch {
            delay(TRACK_REDRAW_MILLIS)
            if (run === trackRun && run.pendingPoints > 0) {
                run.rebuild(SystemClock.elapsedRealtime())
            }
        }
    }

    private fun cancelPendingRebuild() {
        trackRebuildJob?.cancel()
        trackRebuildJob = null
    }

    /**
     * 按当前 [trackPoints]/[trackLevels] 整条重新分段。
     *
     * 只在两处调用：一次性显示（[showTrack]）与色级归并。记录中的逐点延长走
     * [appendTrackPoint]，不经过这里——重放 8 小时的点只为加一个点是不可接受的。
     */
    private fun rebuildRuns() {
        cancelPendingRebuild()
        trackOverlay.graphics.clear()
        trackRuns.clear()
        trackRun = null
        var current: TrackRun? = null
        var previous: GeoPoint? = null
        for (index in trackPoints.indices) {
            val point = trackPoints[index]
            val level = effectiveLevel(trackLevels[index])
            val run = current
            val boundary = TrackRunPlan.boundary(level, run?.level, trackBreaks.getOrElse(index) { false })
            when (boundary) {
                RunBoundary.BREAK -> current = startRun(level).also { it.add(point) }

                RunBoundary.SHARE_PREVIOUS -> {
                    // 旧段补到边界点，新段从上一个点起——两段共享这一个点
                    run?.add(point)
                    current = startRun(level).also { next ->
                        previous?.let(next::add)
                        next.add(point)
                    }
                }

                RunBoundary.CONTINUE -> run?.add(point)
            }
            previous = point
        }
        val now = SystemClock.elapsedRealtime()
        trackRuns.forEach { it.rebuild(now) }
        trackRun = current
    }

    /** 开一段：一条折线、一个 Graphic、一种颜色。 */
    private fun startRun(level: Int): TrackRun {
        val builder = PolylineBuilder(trackSpatialReference)
        val symbol = SimpleLineSymbol(
            SimpleLineSymbolStyle.Solid,
            Color(TrackPalette.colorAt((level + 0.5) / COLOR_LEVELS)),
            TRACK_LINE_WIDTH,
        )
        // 初始几何是空折线：第一段只有一个点时先不画，等第二个点进来再给形状
        val graphic = Graphic(builder.toGeometry(), symbol)
        val run = TrackRun(level, graphic, builder)
        trackRuns += run
        trackOverlay.graphics.add(graphic)
        return run
    }

    /**
     * 段数超过上限时按 `level / 4` 归并成 8 档重画。
     *
     * 极端抖动（速度在某一级边界来回跳）会让段数失控，而一段就是一个 Graphic：上万条
     * 折线时渲染与几何重建都会卡。宁可颜色粗一点，也不要让 Graphic 数量失控——但只归并
     * 一次，8 档已经是“还看得出快慢”的下限，再粗整条就一个颜色了。
     */
    private fun coarsenLevelsIfNeeded() {
        if (trackRuns.size <= MAX_TRACK_RUNS || trackLevelDivisor > 1) {
            return
        }
        trackLevelDivisor = COARSENED_LEVEL_DIVISOR
        Timber.w(
            "轨迹色级段数过多（%d），按 level/%d 归并成 8 档重画",
            trackRuns.size,
            COARSENED_LEVEL_DIVISOR,
        )
        rebuildRuns()
    }

    /** 几何重建节流：每 [TRACK_REDRAW_POINTS] 个点或每 [TRACK_REDRAW_MILLIS] 毫秒一次。 */
    private fun needsRebuild(run: TrackRun, nowMillis: Long): Boolean =
        run.pendingPoints >= TRACK_REDRAW_POINTS ||
            nowMillis - run.lastRebuildAtMillis >= TRACK_REDRAW_MILLIS

    /** 归并后的色级；[trackLevelDivisor] 为 1 时原样返回。 */
    private fun effectiveLevel(level: Int): Int =
        if (trackLevelDivisor <= 1) level else level / trackLevelDivisor

    /** 清空叠加层与全部内部状态；不动要素图层与底图。 */
    private fun clearTrackState() {
        cancelPendingRebuild()
        trackOverlay.graphics.clear()
        trackRuns.clear()
        trackRun = null
        trackPoints.clear()
        trackLevels.clear()
        trackBreaks.clear()
        trackLevelDivisor = 1
    }

    private suspend fun ensureLoaded(id: String) {
        val entry = metas[id] ?: return
        if (id in loaded) {
            return
        }
        loadLayer(entry)
    }

    /** 返回 null 表示成功，否则是失败原因（写入可用性）。 */
    private suspend fun loadLayer(entry: LayerEntry): LayerAvailability? {
        val layer = layers[entry.id.value] ?: return LayerAvailability.MissingTable
        val result = withTimeoutOrNull(LOAD_TIMEOUT_MILLIS) { layer.load() }
        if (result == null) {
            Timber.w("图层加载超时：%s", entry.displayName)
            return LayerAvailability.LoadFailed("加载超时")
        }
        if (result.isFailure) {
            val message = result.exceptionOrNull()?.message ?: "加载失败"
            Timber.w("图层加载失败：%s：%s", entry.displayName, message)
            return LayerAvailability.LoadFailed(message)
        }
        loaded += entry.id.value
        applyStyle(entry, layer)
        return null
    }

    private fun applyStyle(entry: LayerEntry, layer: FeatureLayer) {
        val kind = EsriGeometryKind.of(layer.featureTable?.geometryType)
        try {
            val fallback = SymbolPlanner.defaultFor(kind)
            val plan = RendererPlanner.plan(entry.info.renderer, entry.info.fields, kind)
            layer.renderer = styleFactory.renderer(plan, fallback)

            val labels = LabelPlanner.planAll(entry.info.labels)
            val definitions = styleFactory.labelDefinitions(labels)
            layer.labelDefinitions.clear()
            layer.labelDefinitions.addAll(definitions)
            // 以真正建出来的定义数为准：RawJson 解析失败的条目不会出现在 definitions 里
            layer.labelsEnabled = definitions.isNotEmpty()

            layer.opacity = entry.info.display.opacity.coerceIn(0.0, 1.0).toFloat()
            val minScale = entry.info.display.minScale
            val maxScale = entry.info.display.maxScale
            if (minScale > 0) {
                layer.minScale = minScale
            }
            if (maxScale > 0) {
                layer.maxScale = maxScale
            }
            val expression = entry.info.definitionExpression
            if (expression.isNotBlank()) {
                layer.definitionExpression = expression
            }
        } catch (e: Exception) {
            // 样式失败不该让整层消失，退回默认符号并留痕
            Timber.w(e, "套样式失败：%s", entry.displayName)
            runCatching { layer.renderer = styleFactory.renderer(RendererPlanner.plan(
                com.fshake.mapboard.contract.layers.UniqueValueRendererInfo(),
                entry.info.fields,
                kind,
            ), SymbolPlanner.defaultFor(kind)) }
        }
    }

    private fun objectIdOf(feature: Feature, layer: FeatureLayer): Long? {
        val oidField = layer.featureTable?.fields?.firstOrNull { it.fieldType == FieldType.Oid } ?: return null
        return (feature.attributes[oidField.name] as? Number)?.toLong()
    }

    /** 摘要：第一个非空、非 ID 字段当标题，其余取前三条。 */
    private fun summaryOf(entry: LayerEntry, feature: Feature): List<Pair<String, String>> {
        val fields = AttributeFieldResolver.resolve(
            entry.info.fields,
            tableFields(entry.id).orEmpty(),
        )
        val details = ArrayList<Pair<String, String>>(3)
        for (field in fields) {
            val text = AttributeValueFormatter.format(feature.attributes[field.name])
            if (text.isBlank()) {
                continue
            }
            details += field.displayName to text
            if (details.size == SUMMARY_FIELD_COUNT) {
                break
            }
        }
        return details
    }

    /** 日志用：范围写成 “xmin,ymin,xmax,ymax（wkid=…）”，null 就写 null。 */
    private fun describe(envelope: Envelope?): String = if (envelope == null) {
        "null"
    } else {
        "${envelope.xMin},${envelope.yMin},${envelope.xMax},${envelope.yMax}" +
            "（wkid=${envelope.spatialReference?.wkid}）"
    }

    private fun describe(extent: MapViewExtent?): String = if (extent == null) {
        "null"
    } else {
        "${extent.xmin},${extent.ymin},${extent.xmax},${extent.ymax}（wkid=${extent.wkid}）"
    }

    private fun toAttributeType(field: Field): AttributeFieldType = when (field.fieldType) {
        FieldType.Oid -> AttributeFieldType.OBJECT_ID
        FieldType.GlobalId, FieldType.Guid -> AttributeFieldType.GUID
        FieldType.Int16, FieldType.Int32, FieldType.Int64 -> AttributeFieldType.INTEGER
        FieldType.Float32, FieldType.Float64 -> AttributeFieldType.FLOAT
        FieldType.Date -> AttributeFieldType.DATE
        FieldType.DateOnly -> AttributeFieldType.DATE
        FieldType.TimeOnly -> AttributeFieldType.OTHER
        FieldType.TimestampOffset -> AttributeFieldType.DATE_TIME
        FieldType.Text -> AttributeFieldType.TEXT
        else -> AttributeFieldType.OTHER
    }

    private companion object {
        /** identify 的容差（dp），与现版一致。 */
        const val TOLERANCE_DP = 10f
        const val LOAD_TIMEOUT_MILLIS = 5_000L
        const val DEFAULT_PADDING = 32.0
        const val SUMMARY_FIELD_COUNT = 3
        const val WEB_MERCATOR_WKID = 102100

        /** 轨迹叠加层的固定名字。 */
        const val TRACK_OVERLAY_ID = "track"

        /** 速度色级数，与 `TrackColorScale` 的 32 级一致：色级 → 色带位置的换算用它。 */
        const val COLOR_LEVELS = 32.0

        /** 折线线宽（dp），与现版 GPX 轨迹一致。 */
        const val TRACK_LINE_WIDTH = 4f

        /**
         * 几何重建节流：每 3 个点或每 6 秒重建一次折线。
         *
         * 2 秒一个点时，不节流就是每点重建一条上万点的折线；节流后最多落后 2 个点
         * （约 4 秒），静止时 6 秒内必然补上，视觉上仍是连续的。
         */
        const val TRACK_REDRAW_POINTS = 3
        const val TRACK_REDRAW_MILLIS = 6_000L

        /** 把轨迹缩放进视野时四周留的边距（dp），别让线贴着屏幕边。 */
        const val TRACK_FIT_PADDING = 24.0

        /** 色级段数上限：超过就归并成 8 档（一段一个 Graphic，不能让它失控）。 */
        const val MAX_TRACK_RUNS = 512

        /** 归并倍数：32 级 / 4 = 8 档。 */
        const val COARSENED_LEVEL_DIVISOR = 4

        /** 蓝点定位日志的抽样间隔：每秒一颗，每 30 颗记一行就足够看出“有没有在动”。 */
        const val BLUE_DOT_LOG_EVERY = 30L
    }

    /**
     * 一条“色级连续段”：相邻且色级相同的点共用一条折线、一个 [Graphic]。
     *
     * Esri 的几何不可变，改线只能整条重建，所以这里同时持有 builder（累积点）与 graphic
     * （给渲染用）；重建频率由 [MapRuntime] 的节流决定，[TrackRun] 自己只记账。
     */
    private class TrackRun(
        val level: Int,
        val graphic: Graphic,
        private val builder: PolylineBuilder,
    ) {

        /** 已写进 builder 的点数；少于 2 点时折线是退化几何，先不画。 */
        var pointCount: Int = 0
            private set

        /** 距上一次重建新增的点数。 */
        var pendingPoints: Int = 0
            private set

        /** 上一次重建的时刻（[SystemClock.elapsedRealtime]）。 */
        var lastRebuildAtMillis: Long = 0L
            private set

        /** 追加一个点。坐标顺序是（经度, 纬度），与 WGS84 builder 的 x/y 对应。 */
        fun add(point: GeoPoint) {
            builder.addPoint(point.longitude, point.latitude)
            pointCount++
            pendingPoints++
        }

        /** 把当前 builder 的形状整体换给 graphic；单点先跳过（退化几何不画）。 */
        fun rebuild(nowMillis: Long) {
            if (pointCount < 2) {
                return
            }
            graphic.geometry = builder.toGeometry()
            pendingPoints = 0
            lastRebuildAtMillis = nowMillis
        }
    }
}

/** `Iterator` 没有现成的“取第一个”，又不值得为它引序列。 */
private fun <T> Iterator<T>.nextOrNull(): T? = if (hasNext()) next() else null
