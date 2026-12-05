package com.fshake.mapboard.data.map

import com.arcgismaps.data.Feature
import com.arcgismaps.data.Geodatabase
import com.arcgismaps.data.QueryParameters
import com.arcgismaps.geometry.Envelope
import com.arcgismaps.geometry.GeometryEngine
import com.arcgismaps.geometry.Point
import com.arcgismaps.geometry.SpatialReference
import com.arcgismaps.mapping.ArcGISMap
import com.arcgismaps.mapping.layers.FeatureLayer
import com.arcgismaps.mapping.layers.Layer
import com.arcgismaps.mapping.view.DoubleXY
import com.arcgismaps.toolkit.geoviewcompose.MapViewProxy
import androidx.compose.ui.unit.Dp
import com.fshake.mapboard.contract.layers.MapViewExtent
import com.fshake.mapboard.data.project.ProjectPaths
import com.fshake.mapboard.domain.attribute.AttributeFieldResolver
import com.fshake.mapboard.domain.attribute.AttributeValueFormatter
import com.fshake.mapboard.domain.attribute.TableField
import com.fshake.mapboard.domain.model.AttributeFieldType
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
import com.arcgismaps.data.Field
import com.arcgismaps.data.FieldType
import com.arcgismaps.mapping.view.IdentifyLayerResult
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/**
 * Esri 那一侧的运行时：打开 geodatabase、建图层、套样式、缩放、点选。
 *
 * 对外不暴露任何 Esri 类型（除了给 `:app` 的 MapView 用的 [arcGISMap] 与 [attachProxy]），
 * 领域层只看到 [LayerEntry] 与 [IdentifyHit]。
 *
 * 只加载可见图层的表：27 层里默认只有 2 层可见，其余等开关打开时再 load（见 [setVisible]）。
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

    // ---- 内部 ----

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
    }
}

/** `Iterator` 没有现成的“取第一个”，又不值得为它引序列。 */
private fun <T> Iterator<T>.nextOrNull(): T? = if (hasNext()) next() else null
