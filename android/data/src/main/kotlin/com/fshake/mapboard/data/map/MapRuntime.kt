package com.fshake.mapboard.data.map

import com.arcgismaps.Color
import com.arcgismaps.data.Feature
import com.arcgismaps.data.Geodatabase
import com.arcgismaps.data.QueryParameters
import com.arcgismaps.geometry.Envelope
import com.arcgismaps.geometry.Geometry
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
import com.arcgismaps.mapping.layers.SelectionMode
import com.arcgismaps.mapping.symbology.CompositeSymbol
import com.arcgismaps.mapping.symbology.PictureMarkerSymbol
import com.arcgismaps.mapping.symbology.SimpleFillSymbol
import com.arcgismaps.mapping.symbology.SimpleFillSymbolStyle
import com.arcgismaps.mapping.symbology.SimpleLineSymbol
import com.arcgismaps.mapping.symbology.SimpleLineSymbolStyle
import com.arcgismaps.mapping.symbology.SimpleMarkerSymbol
import com.arcgismaps.mapping.symbology.SimpleMarkerSymbolStyle
import com.arcgismaps.mapping.symbology.Symbol
import com.arcgismaps.mapping.view.DoubleXY
import com.arcgismaps.mapping.view.Graphic
import com.arcgismaps.mapping.view.GraphicsOverlay
import com.arcgismaps.mapping.view.LocationDisplay
import com.arcgismaps.mapping.view.geometryeditor.GeometryEditor
import com.arcgismaps.toolkit.geoviewcompose.MapViewProxy
import androidx.compose.ui.unit.Dp
import com.fshake.mapboard.contract.layers.MapViewExtent
import com.fshake.mapboard.data.project.ProjectPaths
import com.fshake.mapboard.domain.attribute.AttributeFieldResolver
import com.fshake.mapboard.domain.attribute.AttributeValueFormatter
import com.fshake.mapboard.domain.attribute.TableField
import com.fshake.mapboard.domain.error.EditError
import com.fshake.mapboard.domain.model.AttributeFieldType
import com.fshake.mapboard.domain.model.EditingState
import com.fshake.mapboard.domain.model.GeoPoint
import com.fshake.mapboard.domain.model.GeometryKind
import com.fshake.mapboard.domain.model.LayerAvailability
import com.fshake.mapboard.domain.model.LayerEntry
import com.fshake.mapboard.domain.model.LayerId
import com.fshake.mapboard.domain.model.MeasureMode
import com.fshake.mapboard.domain.model.MeasureState
import com.fshake.mapboard.domain.map.ExtentUnion
import com.fshake.mapboard.domain.map.ViewpointMemory
import com.fshake.mapboard.domain.map.ViewpointRules
import com.fshake.mapboard.domain.model.ProjectState
import com.fshake.mapboard.domain.repo.FollowMode
import com.fshake.mapboard.domain.repo.IdentifyHit
import com.fshake.mapboard.domain.repo.TrackHit
import com.fshake.mapboard.contract.color.MbColor
import com.fshake.mapboard.contract.layers.LabelInfo
import com.fshake.mapboard.contract.layers.LayerInfo
import com.fshake.mapboard.contract.layers.SymbolInfo
import com.fshake.mapboard.domain.style.LabelPlanner
import com.fshake.mapboard.domain.style.RendererPlanner
import com.fshake.mapboard.domain.style.SymbolPlanner
import com.fshake.mapboard.domain.track.MeasureMath
import com.fshake.mapboard.domain.track.TrackMath
import com.arcgismaps.data.Field
import com.arcgismaps.data.FieldType
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import timber.log.Timber

/**
 * Esri 那一侧的运行时：打开 geodatabase、建图层、套样式、缩放、点选、轨迹叠加与蓝点。
 *
 * 对外不暴露任何 Esri 类型（除了给 `:app` 的 MapView 用的 [arcGISMap]、[attachProxy]、
 * [takeOverlays] 与 [attachLocationDisplay]），领域层只看到 [LayerEntry]、[IdentifyHit]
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

    /**
     * 当前地图对象。
     *
     * 不再是“一辈子一张”：视图被重建（Activity 被系统回收后回来、旧视图没释放）时，
     * 旧地图可能还被旧 `MapView` 占着，`setMap` 会抛 `ObjectAlreadyOwnedException`。
     * 这时换一张新地图并把图层重建上去（见 [rebuildMap]）。
     *
     * **界面不要订阅这个流**：换图只发生在 [prepareMapForActivity] 里，而它由界面在组合开头
     * 调一次、拿返回值渲染；界面若同时订阅，旧窗口那套组合会在换图后拿到新地图，对着自己
     * 那个还活着的 `MapView` 再 `setMap` 一次，正好撞回所有权异常（2026-12-08 的崩溃）。
     * 这个流只给数据层自己用（如 [MapViewModel] 里那条“地图被换掉就重挂底图”的收集）。
     */
    private val mutableMap = MutableStateFlow(newMap())

    val map: StateFlow<ArcGISMap> = mutableMap.asStateFlow()

    /** 同步取值：内部与不需要订阅的调用方用；与 [map] 指向同一个对象。 */
    val arcGISMap: ArcGISMap get() = mutableMap.value

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var proxy: MapViewProxy? = null

    /** 当前是否有一个视图挂在运行时上；重复挂载说明上一个视图没被释放。 */
    private var viewAttached = false

    /** 视图编号：每次 [attachProxy] 自增，[detachView] 靠它认领“这是不是我这个视图”。 */
    private var viewEpoch = 0

    /** 最近一次加载的工程状态：地图重建时用它把图层原样搭回来。 */
    private var lastState: ProjectState? = null

    /** 当前图层顺序（`Layers[0]` 在最上层）。重排与重开都按它，不能依赖 `metas` 的插入序。 */
    private var layerOrder: List<String> = emptyList()

    /** 上一次挂载地图视图的 Activity 标识；变了说明是 Activity 重建，要换一张地图。 */
    private var lastSurfaceToken: Int? = null

    /** 编辑会话：编辑器由 `:app` 建好后经 [attachGeometryEditor] 交进来。 */
    private val session = GeometryEditSession(scope) { snapSources() }

    /** 会话状态，界面据它显示编辑条。 */
    val editing: StateFlow<EditingState> = session.state

    private var editor: GeometryEditor? = null

    /** 吸附开关（来自设置；起会话时读取）。 */
    private var snappingEnabled: Boolean = true

    /**
     * 屏幕密度（dp → px）。
     *
     * 轨迹命中容差要按“视觉 10dp”算，而 `screenToLocation` 吃的是**像素**；不换算就等于
     * 10 像素（420dpi 机器上约 3.6dp），同一处点要素能中、点轨迹线点不中。
     */
    private var density: Float = 1f
    /**
     * 视点记忆：用户真正看到过的位置，以及“等视图挂上再恢复”的排队目标。
     *
     * 单独成类是为了能被 JVM 单测钉死（Esri 对象在单测里造不出来）；规则与取舍见
     * [ViewpointMemory] 的注释。
     */
    private val viewpoints = ViewpointMemory()
    private var geodatabase: Geodatabase? = null
    private var basemapLayer: Layer? = null

    /**
     * 定位显示（蓝点 + 精度圈 + 朝向箭头）。由 `:app` 在 Compose 里 `rememberLocationDisplay`
     * 出来再交进来，[setFollowEnabled] 也作用在它上面。
     */
    private var locationDisplay: LocationDisplay? = null

    /**
     * 蓝点桥的数据源（[attachLocationDisplay] 交进来的那个）。
     *
     * 单独存一份：[refreshLocationDisplay] 要重启它。`display.dataSource` 会随换 display 而变，
     * 从那里取可能重启到别的对象；这里只记我们自己交进去的那一个。
     */
    private var locationDataSource: LocationDataSource? = null

    /**
     * 进行中的 [refreshLocationDisplay] 作业。
     *
     * 用列表而不是单个句柄：连续两次亮屏时，前一个作业可能正被后一个 `join` 等待，
     * 只记最新那个的话，视图销毁时取消不到前一个——它可能已经进了 `start()`，
     * 数据源就被留在 Started。
     */
    private val refreshJobs = mutableListOf<Job>()

    /** 观察 [locationDisplay] 的 autoPanMode：用户拖图时 SDK 会自己退回 Off，界面要跟上。 */
    private var followJob: Job? = null

    private val mutableFollowEnabled = MutableStateFlow(false)

    /** 跟随蓝点的真实状态（SDK 那一侧的口径），交给界面开关读回。 */
    val followEnabled: StateFlow<Boolean> = mutableFollowEnabled.asStateFlow()

    /**
     * 折线几何的坐标系。
     *
     * 输入是经纬度，所以几何建在 WGS84 上、按（经度, 纬度）放点，投影交给渲染端——
     * 地图是 Web Mercator，若在 Web Mercator 的 builder 里塞 121.5 这样的度数，
     * 会被当成“121.5 米”，整条轨迹挤在原点附近。
     */
    private val trackSpatialReference: SpatialReference = SpatialReference.wgs84()

    private val layers = LinkedHashMap<String, FeatureLayer>()
    private val metas = LinkedHashMap<String, LayerEntry>()
    private val loaded = HashSet<String>()

    /**
     * 挂上地图视图，返回这个视图的编号。
     *
     * 编号用于 [detachView]：旧窗口的视图可能新视图挂上之后才销毁（退出后立刻重进的场景
     * 就是“新 Activity 先组合、旧 Activity 后销毁”），无条件清理会把新视图的代理、定位、
     * 编辑器一起拆掉，表现为重进后识别/缩放/绘制全部静默失效。
     *
     * 换图不在这里做：所有权由 [prepareMapForActivity] 在组合之前统一处理，
     * 这里再换会让界面拿着旧对象（界面不订阅地图流了）。
     */
    fun attachProxy(value: MapViewProxy, density: Float): Int {
        viewEpoch += 1
        viewAttached = true
        proxy = value
        this.density = density
        // 视图换代后**唯一**的恢复点：目标取自记忆，恢复一定发给这个新视图。
        // 早先的恢复写在 rebuildMap 里、走“当前代理”：新旧视图交叠时（新 Activity 先组合、
        // 旧 Activity 后销毁）恢复落到正在销毁的旧视图上，新视图就停在默认的世界范围——
        // 用户看到的是“闪一下重新加载，然后变成世界地图”（2026-12-12 报的）。
        val target = viewpoints.onViewAttached()
        if (target != null) {
            val epoch = viewEpoch
            scope.launch {
                // 视图可能在这条协程跑起来之前又没了：保持恢复态，等下一个视图接手
                val view = proxy ?: return@launch
                val restored = try {
                    applyViewpoint(view, target, RESTORE_PADDING)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // 与 fitPoints 同一口径：Esri 调用抛异常时不能让它冒到主线程的未捕获处理器
                    Timber.w(e, "视点恢复异常")
                    false
                }
                // 迟到的恢复属于上一个视图：不能拿它的失败去改写当前视图的恢复态
                if (epoch != viewEpoch) {
                    return@launch
                }
                if (!restored) {
                    viewpoints.onRestoreFailed()
                    Timber.w("视点恢复失败：%s", describe(target))
                }
            }
        }
        return viewEpoch
    }

    /**
     * 视图销毁时调用：放掉代理，并允许下一个视图继续用同一张地图。
     *
     * [epoch] 必须是 [attachProxy] 的回执；与当前视图的编号不一致说明这是过期的旧视图，
     * 什么都不做——它清理的东西现在属于新视图。
     */
    fun detachView(epoch: Int) {
        if (epoch != viewEpoch) {
            Timber.i("忽略过期视图的 detachView（编号 %d，当前 %d）", epoch, viewEpoch)
            return
        }
        viewAttached = false
        proxy = null
        viewpoints.onViewDetached()
        locationDisplay = null
        locationDataSource = null
        // 先换一份列表再取消：cancel() 可能同步跑起协程的 finally（Main.immediate），
        // 那个 finally 会从 refreshJobs 里 remove；边遍历边改会撞并发修改异常，
        // 后半段 followJob/locationJobs 的清理就执行不到了
        val pendingRefreshes = refreshJobs.toList()
        refreshJobs.clear()
        pendingRefreshes.forEach { it.cancel() }
        followJob?.cancel()
        followJob = null
        locationJobs.forEach { it.cancel() }
        locationJobs.clear()
    }

    /**
     * 换一张新地图并把工程原样搭回来。
     *
     * 只在“旧视图没释放”这条异常路径上调用：正常进出地图页不重建，否则进一次设置页
     * 就要重新加载 27 个图层。
     *
     * **对象换代必须同步**：`mutableMap` 就地换掉，只有会话重绑放到协程里。
     * 若连换对象都推进协程，本次组合读到的还是旧地图，`MapView.setMap` 照样会撞上旧视图的
     * 所有权——`withContext(Dispatchers.Main)` 一定会派发到下一条消息，并不等于“马上”。
     * 没有工程时也一样要换：`lastState` 为 null 只说明没有图层要搬，不是“不用换图”。
     */
    private fun rebuildMap() {
        val state = lastState
        val fresh = newMap()
        if (state == null) {
            mutableMap.value = fresh
            return
        }
        val moved = moveLayersToNewMap(mutableMap.value, fresh, state)
        mutableMap.value = fresh
        scope.launch {
            // R1：先试“搬图层”的快路——地数据库、FeatureLayer、已加载状态都原样带走，
            // 转屏后不重新打开 124 MB 的库、也不重新加载 27 张表；失败了再走整图重建。
            if (!moved) {
                Timber.w("图层搬迁失败，退回整图重建")
                hardRebuild(state)
            }
            rebindSessionAfterRebuild()
            // 视点不在这里恢复：此刻的 proxy 可能还是即将销毁的旧视图。统一交给新视图的
            // attachProxy（见那里的注释），恢复才打在真正要看的那张图上。
            Timber.i("地图已重建：图层 %d 个（搬迁=%s）", state.layers.size, moved)
        }
    }

    /**
     * 快路：把现有图层对象从旧地图 [old] 摘下来挂到新地图 [fresh] 上。
     *
     * Esri 的图层同一时刻只能属于一张地图，所以必须“先全摘、再全挂”；
     * 底图在最底层（索引 0），其余按 `layers.json` 的顺序。
     *
     * 不切线程：调用方已经在主线程，而 `withContext(Dispatchers.Main)` 会把“换地图对象”
     * 推后一条消息——组合阶段就用不上新图了（见 [rebuildMap] 的说明）。
     */
    private fun moveLayersToNewMap(
        old: ArcGISMap,
        fresh: ArcGISMap,
        state: ProjectState,
    ): Boolean = runCatching {
        val ordered = state.layers.mapNotNull { layers[it.id.value] }
        val base = basemapLayer
        (listOfNotNull(base) + ordered).forEach { layer ->
            old.operationalLayers.remove(layer)
        }
        // 与 loadLayers 同一口径：倒序追加后把底图放回索引 0（索引 0 是最下层）
        ordered.asReversed().forEach { fresh.operationalLayers.add(it) }
        base?.let { fresh.operationalLayers.add(0, it) }
    }.isSuccess

    /**
     * 临时关掉地数据库（关掉 Esri 句柄），执行 [block]，再按上次加载的工程把图层接回来。
     *
     * 导出 `.mbmpkg` 必须走这条路：库开着的时候 `-wal`/`-shm` 里可能有没 checkpoint 的改动，
     * 直接拷主库文件会导出一份“看起来正常、桌面端却缺数据”的包。
     * 返回 false 表示当前没有已加载的工程（调用方应提示“先导入地图包”）。
     */
    suspend fun withGeodatabaseClosed(block: suspend () -> Unit): Boolean {
        val state = lastState ?: return false
        // 重开时要还原“现在的”显隐/样式/顺序：`lastState` 只记录进工程那一刻，
        // 本次会话改过的东西都在 `metas` 里（并已写进 layers.json），所以在这里合成一份
        val current = state.copy(layers = currentEntries(state.layers))
        val base = basemapLayer
        clearLayers()
        // clearLayers 只摘要素层，底图还在 operationalLayers 里；不先摘掉，重开时它会落到最上层
        base?.let { runCatching { arcGISMap.operationalLayers.remove(it) } }
        try {
            block()
        } finally {
            loadLayers(current)
            // 底图对象留着：`basemapLayer` 置空会让之后的换底图叠第二层、重排也找不回它
            base?.let {
                basemapLayer = it
                arcGISMap.operationalLayers.add(0, it)
            }
            rebindSessionAfterRebuild()
            restoreSavedViewpoint()
        }
        return true
    }

    /** 按当前顺序取出生效中的图层配置（`metas` 里的副本才是含本次改动的）。 */
    private fun currentEntries(fallback: List<LayerEntry>): List<LayerEntry> {
        val ordered = layerOrder.mapNotNull { metas[it] }
        return if (ordered.size == fallback.size) ordered else fallback
    }

    /** 退路：关库、清空、整图重建（旧逻辑，保留给“图层搬不动”的情况）。 */
    private suspend fun hardRebuild(state: ProjectState) {
        clearLayers()
        basemapLayer = null
        // 这里**不再换地图对象**（2026-12-08）：界面每个组合只拿自己那一张，
        // 在协程里再换一张会让画面上那张图永远等不到图层（图层都搭到新对象上了）
        loadLayers(state)
    }

    /**
     * 重建后把正在编辑的会话接到新图层对象上。
     *
     * `clearLayers()` 会关掉旧 geodatabase，会话里缓存的 `FeatureLayer`/`Feature` 随之作废；
     * 不重绑的话“画一半→旋转→保存”会写一张已关闭的表。要素查不回来（被删了）就取消会话，
     * 免得用户对着一个不存在的要素继续画。
     */
    private suspend fun rebindSessionAfterRebuild() {
        val entry = session.targetEntry ?: return
        val newLayer = layers[entry.id.value] ?: run {
            Timber.w("重建后找不到图层 %s，取消编辑会话", entry.id.value)
            session.cancel()
            return
        }
        if (entry.id.value !in loaded) {
            ensureLoaded(entry.id.value)
        }
        val newFeature = if (session.isCreating) {
            newLayer.featureTable?.createFeature()
        } else {
            session.editingObjectId?.let { objectId -> queryFeature(newLayer, objectId) }
        }
        if (newFeature == null) {
            Timber.w("重建后找不到要素，取消编辑会话")
            session.cancel()
            return
        }
        session.rebind(newLayer, entry, newFeature)
    }

    private fun newMap(): ArcGISMap = ArcGISMap(SpatialReference.webMercator())

    /** 接上（或换掉、断开）编辑器。编辑器由 Compose 创建，`:data` 只持有句柄。 */
    fun attachGeometryEditor(value: GeometryEditor?) {
        editor = value
        session.attach(value, snappingEnabled)
    }

    /**
     * 断开编辑器，但只在这个编辑器仍属于当前视图时才断。
     *
     * 与 [detachView] 同一个理由：旧窗口的视图可能在新视图挂好之后才销毁，
     * 无条件 `attach(null)` 会把新视图刚挂上的编辑器清掉，编辑会话随之作废。
     */
    fun detachGeometryEditor(value: GeometryEditor) {
        if (editor !== value) {
            Timber.i("忽略过期视图的编辑器断开")
            return
        }
        attachGeometryEditor(null)
    }

    fun setSnappingEnabled(enabled: Boolean) {
        snappingEnabled = enabled
    }

    /** 开始绘制；图层与要素表都在运行时里解析。 */
    fun startCreate(layerId: LayerId): Boolean {
        val entry = metas[layerId.value] ?: return false
        val layer = layers[layerId.value] ?: return false
        return session.startCreate(layer, entry, snappingEnabled)
    }

    /** 开始编辑已有要素的几何。 */
    suspend fun startEdit(layerId: LayerId, objectId: Long): Boolean {
        val entry = metas[layerId.value] ?: return false
        val layer = layers[layerId.value] ?: return false
        if (layerId.value !in loaded) {
            ensureLoaded(layerId.value)
        }
        val feature = queryFeature(layer, objectId) ?: return false
        return session.startEdit(layer, feature, entry, snappingEnabled, objectId)
    }

    /** 按 OID 查一个要素（带几何）。查询失败或不存在返回 null。 */
    suspend fun queryFeature(layer: FeatureLayer, objectId: Long): Feature? {
        val table = layer.featureTable ?: return null
        val params = QueryParameters().apply {
            objectIds.add(objectId)
            returnGeometry = true
        }
        return table.queryFeatures(params).getOrNull()?.iterator()?.nextOrNull()
    }

    /** 当前会话里的要素（新建时是草稿要素），供属性编辑读写。 */
    fun sessionFeature(): Feature? = session.editingFeature

    /** 会话目标图层。 */
    fun sessionLayer(): FeatureLayer? = session.targetLayer

    /** 保存前校验；返回 null 表示可以保存。 */
    fun sessionValidationError(): EditError? = session.validationError()

    /** 起会话那一刻的几何（撤销“改几何”时写回旧形状要用）。 */
    fun sessionInitialGeometryJson(): String? = session.initialGeometryJson()

    fun sessionFinish(): Geometry? = session.finish()

    /** 保存成功后清会话（失败时由 sessionResume 把会话还回去）。 */
    fun sessionClear() = session.clearAfterSave()

    /** 保存写库失败时把会话原样还回去，让用户能修好再点一次保存。 */
    fun sessionResume(geometry: Geometry) = session.resumeAfterFailedSave(geometry)

    fun sessionCancel() = session.cancel()

    fun sessionUndo() = session.undoDraft()

    fun sessionRedo() = session.redoDraft()

    fun sessionDeleteSelected() = session.deleteSelectedElement()

    fun sessionAddPart(): Boolean = session.addPart()

    /**
     * Activity 换了就换一张地图。
     *
     * 为什么必须换：`geoview-compose` 在组合阶段就把 `arcGISMap` 塞给 `MapView`，而旧 Activity
     * 的视图可能还没销毁——同一个 `ArcGISMap` 被两个 `MapView` 同时持有就会抛
     * `ObjectAlreadyOwnedException`（小米14 上实测到过）。换图的决定必须发生在组合之前，
     * 所以由界面在组合开头带着 Activity 的标识来问一次；同一 Activity 内来回导航不会换。
     *
     * 叠加层不跟这个判断走：它的换代条件是“又有一个视图来取”，见 [takeOverlays]。
     * 两件事拆开是有意的——Activity 换了不等于一定来了新视图，来了新视图也不一定是
     * Activity 换（同一 Activity 内离开再回来同样会新建 `MapView`）。
     */
    fun prepareMapForActivity(token: Int): ArcGISMap {
        val previous = lastSurfaceToken
        lastSurfaceToken = token
        // 要换图的情况有两种：Activity 换了，或者上一个视图还没放手。
        // 后者就是“退出后立刻重进”的崩溃点（2026-12-08 用 CLEAR_TASK 重进稳定复现）：
        // 新视图在组合阶段就 setMap，而旧视图还占着当前这张图。
        // 换完图顺手把 viewAttached 归零：这张新图还没有主人，等新视图 attachProxy 再置回。
        if (previous != null && (previous != token || viewAttached)) {
            Timber.i("Activity 已更换（%d → %d），重建地图对象", previous, token)
            rebuildMap()
            viewAttached = false
        }
        return mutableMap.value
    }

    /** 编辑器是否已挂上（首帧之前、地图重建期间为 false）。 */
    fun hasEditor(): Boolean = editor != null

    /**
     * 吸附源：可见、已加载、且 `layers.json` 允许捕捉的要素图层。
     *
     * 只给这些图层开源，是因为吸到看不见的图层等于“点着点着跳到屏幕外”。
     */
    private fun snapSources(): List<FeatureLayer> = layers.entries
        .filter { (id, layer) ->
            layer.isVisible &&
                id in loaded &&
                metas[id]?.info?.interaction?.canCatch == true
        }
        .map { it.value }

    /**
     * 地图回调上来的当前范围。
     *
     * 不直接覆盖保存值：新视图在恢复落地前会先报一次默认的世界范围，那不是用户的位置
     * （规则见 [ViewpointMemory.onExtentChanged]）。
     */
    fun updateViewpoint(extent: MapViewExtent?) {
        if (extent == null) {
            return
        }
        viewpoints.onExtentChanged(extent)
    }

    suspend fun loadLayers(state: ProjectState): List<LayerEntry> {
        // 地图重建（视图重复挂载）时要用这份状态把图层搭回来
        lastState = state
        layerOrder = state.layers.map { it.id.value }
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

    /**
     * 按给定顺序重排地图图层。
     *
     * Esri 按“添加到地图”的先后绘制，改顺序只能整组重建：先全部移出，再按新顺序挂回去。
     * 只动顺序、不重载数据——图层对象还是原来那些。
     */
    suspend fun applyLayerOrder(ids: List<LayerId>) = withContext(Dispatchers.Main) {
        val map = arcGISMap ?: return@withContext
        val ordered = ids.mapNotNull { layers[it.value] }
        if (ordered.isEmpty()) {
            return@withContext
        }
        val layersNow = map.operationalLayers
        layersNow.removeAll(layersNow.toList())
        // 记住新顺序：导出期间关库重开、转屏搬图层都要按它还原，不能退回 metas 的插入序
        layerOrder = ordered.map { it.id }
        // 口径与 loadLayers 一致：`Layers[0]` 是最上层，所以倒序追加、最后把底图塞回索引 0。
        // 早先这里顺序追加，导致拖动一次图层顺序就整体翻转、底图还从地图上掉了下来。
        ordered.asReversed().forEach { layer -> layersNow.add(layer) }
        basemapLayer?.let { base -> layersNow.add(0, base) }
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
        val view = proxy
        if (view == null) {
            // 视图还没挂上：投影后排队，等 attachProxy 补发。记下的必须是米制值——
            // ViewpointMemory 的契约是 Web Mercator，轨迹判定（TrackViewport）也按米算。
            val target = projectedViewpoint(extent) ?: return false
            viewpoints.rememberForNextView(target)
            return true
        }
        if (!applyViewpoint(view, extent, DEFAULT_PADDING)) {
            return false
        }
        // 与上面同一条理由：记住投影后的米制视点，别把度数写进记忆
        projectedViewpoint(extent)?.let { viewpoints.remember(it) }
        return true
    }

    /** 视点投到地图坐标系后的米制形态；认不出的坐标系或投影失败返回 `null`。 */
    private fun projectedViewpoint(extent: MapViewExtent): MapViewExtent? {
        val crs = ViewpointRules.crsOf(extent)
        if (crs == ViewpointRules.Crs.UNKNOWN) {
            return null
        }
        val envelope = projectedEnvelope(extent, crs) ?: return null
        return MapViewExtent(
            envelope.xMin,
            envelope.yMin,
            envelope.xMax,
            envelope.yMax,
            WEB_MERCATOR_WKID,
            3857,
        )
    }

    /**
     * 把视点交给指定视图；失败返回 false。
     *
     * 单独抽出来是为了让“恢复”与“用户指定视点”共用同一条 Esri 调用，同时**不碰记忆**：
     * 恢复的目标本来就在记忆里，回写它没有意义，还会把“恢复失败”洗成“恢复成功”。
     *
     * [padding] 由调用方给：恢复传 0（见 [RESTORE_PADDING]），显式缩放传 [DEFAULT_PADDING]。
     */
    private suspend fun applyViewpoint(view: MapViewProxy, extent: MapViewExtent, padding: Double): Boolean {
        val crs = ViewpointRules.crsOf(extent)
        if (crs == ViewpointRules.Crs.UNKNOWN) {
            Timber.w("视点坐标系无法识别（wkid=%d），跳过：%s", extent.wkid, describe(extent))
            return false
        }
        val envelope = projectedEnvelope(extent, crs) ?: run {
            // 坐标系认得但投影不出来（非法度数等）：与“认不出坐标系”分开记，否则排查时被误导
            Timber.w("视点投影失败（wkid=%d）：%s", extent.wkid, describe(extent))
            return false
        }
        return view.setViewpointGeometry(envelope, padding)?.isSuccess == true
    }

    /**
     * 视点 → 地图坐标系（Web Mercator）包络。
     *
     * 工程文件里的视点可能写在 WGS84 度里（桌面端导出、旧版本留下的）：当成米会落到
     * 零经度零纬度附近（2026-12-12 小米14 实测，整屏只有 “Map data not yet available”）。
     */
    private fun projectedEnvelope(extent: MapViewExtent, crs: ViewpointRules.Crs): Envelope? {
        val source = when (crs) {
            ViewpointRules.Crs.WEB_MERCATOR -> SpatialReference.webMercator()
            ViewpointRules.Crs.WGS84 -> SpatialReference.wgs84()
            ViewpointRules.Crs.UNKNOWN -> return null
        }
        val envelope = Envelope(
            extent.xmin,
            extent.ymin,
            extent.xmax,
            extent.ymax,
            spatialReference = source,
        )
        // 与 zoomToLayer 同一条路：不赌 setViewpointGeometry 自己会不会投影
        return toMapExtent(envelope)
    }

    /**
     * 按保存的视点把画面拉回来：重开库、删图层这类“图层动了但视图没换”的操作之后用。
     *
     * 与恢复同一条路（零内边距），失败只记日志：回位失败不该让删图层或导出整段失败。
     */
    private suspend fun restoreSavedViewpoint() {
        val target = viewpoints.current ?: return
        val view = proxy ?: return
        val restored = try {
            applyViewpoint(view, target, RESTORE_PADDING)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "视点回位异常")
            false
        }
        if (!restored) {
            Timber.w("视点回位失败：%s", describe(target))
        }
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

    /**
     * 选中一个要素并返回它的摘要（属性表“定位”、查询结果“定位”用）。
     *
     * 比“先 selectFeature 再查一次摘要”少一次往返，也让“选中了什么”与“卡片显示什么”
     * 天然是同一个要素。找不到要素时返回 null（图层被换掉、要素被删）。
     */
    suspend fun locateFeature(layerId: LayerId, objectId: Long): IdentifyHit? {
        val layer = layers[layerId.value] ?: return null
        val entry = metas[layerId.value] ?: return null
        if (layerId.value !in loaded) {
            ensureLoaded(layerId.value)
        }
        val feature = queryFeature(layer, objectId) ?: return null
        // 清的是**全部图层**的选中：属性表对 B 图层“定位”时，A 图层上一次点选的高亮必须一起
        // 灭掉，否则图上同时亮着两个要素，而摘要卡只剩一个（2026-12-05 复核发现）
        clearSelection()
        layer.selectFeature(feature)
        return IdentifyHit(
            layerId = entry.id,
            objectId = objectId,
            title = entry.displayName,
            details = summaryOf(entry, feature),
        )
    }

    fun clearSelection() {
        layers.values.forEach { runCatching { it.clearSelection() } }
    }

    /**
     * 按条件把该图层的要素**全部**选中，并缩放到结果范围；返回命中数。
     *
     * 选中态交给 SDK 渲染（与桌面 `QueryFeaturesViewModel` 的 `SelectFeaturesAsync` 同一口径）：
     * 自己画一层覆盖层，会与要素的压盖关系、符号渲染脱节，选中色也会和桌面不一致。
     *
     * 返回 **-1 表示查询本身失败**（图层没加载、查询参数非法、库出错）：调用方要把它与
     * “命中 0 条”分开提示，否则“库坏了”会被显示成“没有符合条件的要素”。
     */
    suspend fun selectFeaturesWhere(layerId: LayerId, where: String?): Int {
        val layer = layers[layerId.value] ?: return -1
        if (layerId.value !in loaded) {
            ensureLoaded(layerId.value)
        }
        val params = QueryParameters().apply {
            if (!where.isNullOrBlank()) {
                whereClause = where
            }
            returnGeometry = true
        }
        // 先数命中再决定要不要动选中：`SelectionMode.New` 会清空该图层原有的选中，
        // 0 命中时如果先选再判，上一次的高亮就被无缘无故清掉了
        val count = runCatching { layer.featureTable?.queryFeatureCount(params)?.getOrNull() }
            .getOrNull() ?: return -1
        if (count <= 0) {
            return 0
        }
        // 清的是**全部图层**的选中：先点选 A 图层某个要素、再查询 B 图层时，
        // A 的高亮必须一起灭掉，否则图上同时亮着两处，而摘要卡已经清空
        clearSelection()
        val result = layer.selectFeatures(params, SelectionMode.New).getOrNull() ?: return -1
        // 只遍历一次就地累加范围：上万条命中时把要素全量 toList() 会在主线程上卡住，
        // 而这里只要一个包围盒
        var xmin = Double.MAX_VALUE
        var ymin = Double.MAX_VALUE
        var xmax = -Double.MAX_VALUE
        var ymax = -Double.MAX_VALUE
        var reference: SpatialReference? = null
        var hits = 0
        result.forEach { feature ->
            hits++
            val extent = runCatching { feature.geometry?.extent }.getOrNull() ?: return@forEach
            if (reference == null) {
                reference = extent.spatialReference
            }
            xmin = minOf(xmin, extent.xMin)
            ymin = minOf(ymin, extent.yMin)
            xmax = maxOf(xmax, extent.xMax)
            ymax = maxOf(ymax, extent.yMax)
        }
        if (reference != null && xmin <= xmax) {
            val envelope = Envelope(xmin, ymin, xmax, ymax, spatialReference = reference)
            proxy?.setViewpointGeometry(envelope, DEFAULT_PADDING)
        }
        return hits
    }

    /**
     * 删除一个图层：从工程状态里去掉，并删掉地数据库里的表。
     *
     * **必须整库关掉再删**：`Geodatabase.deleteTable` 在表仍被 `FeatureLayer` 持有时会返回成功
     * 但物理表还在（2026-12-06 实测：删完 `sqlite_master` 与 `GDB_Items` 里都还有那张表，
     * 等于“界面上没了、包里还留着”，导出的地图包会把已删数据带走）。所以这里关库、
     * 用一个新句柄删表、再按剩下的图层重开——删图层是低频操作，多花几秒换“真的删掉”。
     *
     * 返回 false 表示表没能删掉（不存在/被占用），调用方据此提示一句；工程里已经当它删掉了。
     */
    suspend fun deleteLayer(id: LayerId): Boolean {
        val name = id.value
        // 重开时要还原“现在的”样式/显隐/顺序，不能拿 `lastState`——它只是进工程那一刻的快照，
        // 本次会话改过的颜色、隐藏掉的图层、拖过的顺序都在 `metas`/`layerOrder` 里。
        // 必须在摘层**之前**合成，摘完 `currentEntries` 会因数量对不上退回旧配置。
        val remaining = lastState?.let { state ->
            state.copy(layers = currentEntries(state.layers).filterNot { it.id == id })
        }
        layers.remove(name)?.let { layer ->
            runCatching { arcGISMap.operationalLayers.remove(layer) }
        }
        metas.remove(name)
        loaded.remove(name)
        layerOrder = layerOrder.filterNot { it == name }
        val databaseFile = File(paths.geodatabase.absolutePath)
        clearLayers()
        val deleted = runCatching {
            val database = Geodatabase(databaseFile.absolutePath)
            database.load().getOrThrow()
            try {
                database.deleteTable(name).getOrThrow()
                true
            } finally {
                runCatching { database.close() }
            }
        }.onFailure { error ->
            Timber.w(error, "删除图层表失败：%s", name)
        }.getOrDefault(false)
        // 按剩下的图层重开整库：表删掉了，但其它图层还得继续画
        remaining?.let { state ->
            loadLayers(state)
            restoreSavedViewpoint()
        }
        return deleted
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

    fun currentViewpoint(): MapViewExtent? = viewpoints.current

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

    /** 按 id 取要素图层（编辑要直接操作它）。 */
    fun layerFor(layerId: LayerId): FeatureLayer? = layers[layerId.value]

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

    /** 已显示的轨迹，按 id（会话 id 的字符串）索引；顺序即创建顺序。 */
    private val trackLayers = LinkedHashMap<String, TrackLayer>()

    /**
     * 一套叠加层：轨迹一个、标志一个、量算一个。
     *
     * 为什么所有轨迹共用一个恒定层，而不是每条轨迹一个层：多条轨迹各占一层，多一条就要在
     * 组合之后往 `MapView` 上挂一层（层列表一变，`geoview-compose` 就得整表比对再重挂）。
     * 共享一个恒定层，多一条轨迹只是往里加图形，`MapView` 的层列表始终是这三层。
     *
     * 又为什么是“一套”而不是三个进程级常量：`GraphicsOverlay` 与 `ArcGISMap` 一样有**所有权**
     * ——同一个对象同一时刻只能挂在一个 `MapView` 上。若把它们做成进程级常量，Activity 重建
     * （旋转、深浅色切换、字号/语言变更、分屏改尺寸）时新视图组合进来，`MapView` 的
     * `graphicsOverlays.addAll` 就会抛 `ObjectAlreadyOwnedException`（2026-12-07 07:58 小米14
     * 崩溃，栈顶正是 `MutableListImpl.add` → `CoreVector.nativeAdd`）。所以层要跟着视图换代，
     * 每来一个新视图就整组换新（见 [takeOverlays]）。
     */
    private class OverlaySet {
        /** 所有轨迹共用的轨迹层：线段、段间虚线都画在这里。 */
        val track = GraphicsOverlay().apply { id = TRACK_OVERLAY_ID }

        /**
         * 轨迹选中点标志的叠加层。
         *
         * 单独一层是为了**压住轨迹线**：同一个 `GraphicsOverlay` 里，线段在重建色级段/兜底重建时
         * 会被重新加入，一旦加在标志之后就画在圆环上面（真机截图放大 8 倍可见红线穿过白心，
         * 看起来像“点掉到了线下面”）。列表顺序 = 绘制顺序，这一层排在轨迹层之后。
         */
        val marker = GraphicsOverlay().apply { id = TRACK_MARKER_OVERLAY_ID }

        /** 量算图形的叠加层：点、折线、面都画在这一层，与轨迹分开，避免“关全部轨迹”把它清掉。 */
        val measure = GraphicsOverlay().apply { id = MEASURE_OVERLAY_ID }

        /** 挂给 `MapView` 的顺序就是绘制顺序：轨迹在下、标志在上、量算最上。 */
        val all: List<GraphicsOverlay> = listOf(track, marker, measure)
    }

    /** 当前这一套叠加层；每次有新视图来取就整组换代（见 [takeOverlays]）。 */
    private var overlays = OverlaySet()

    /** 当前这一套是否已经交给过某个视图。交出去过，就不能再交给第二个。 */
    private var overlaysTaken = false

    /**
     * 取一套给本次视图用的叠加层，交给 Compose 的 `MapView(graphicsOverlays = …)`。
     *
     * 触发条件是“**又有一个 `MapView` 要挂层了**”，不是“Activity 换了”：上一个视图就算已经
     * 销毁，它挂过的那些层也未必算“无主”——2026-12-07 07:58 那次崩溃正是新视图的 `addAll`
     * 撞上了旧视图留下的所有权。所以每取一次就整组换新，且调用方必须在新 `MapView` 组合之前
     * 取（`MapScreen` 组合开头 `remember { }` 一次），保证这一套不会被第二个视图共用。
     *
     * 只能整组换、不能只换被占住的那一层：一套里的层是成对的（标志层要压在轨迹层之上、
     * 量算层要独立），新旧混用既乱顺序又乱所有权。
     *
     * 旧层里的 `Graphic` 搬不过来（图形属于它所在的那一层），所以重建走“按缓存数据重画”：
     * 轨迹的点在 [TrackLayer] 里、量算的点在 [measurePoints] 里，数据都还在。
     */
    fun takeOverlays(): List<GraphicsOverlay> {
        if (overlaysTaken) {
            Timber.i("新视图取叠加层：整组换代（已显示轨迹 %d 条）", trackLayers.size)
            rotateOverlays()
        }
        overlaysTaken = true
        return overlays.all
    }

    /** 换一整套叠加层，并把已经画好的东西在新层上重建。 */
    private fun rotateOverlays() {
        overlays = OverlaySet()
        trackLayers.values.forEach { it.rebind(overlays.track, overlays.marker) }
        redrawMeasure()
    }

    /**
     * 用一整条轨迹重建某一条叠加层（历史轨迹、导入的 GPX、停止后定稿都走它）。
     *
     * [trackId] 相同就是“替换这一条”，不同则新增一条——多条轨迹因此可以同时显示。
     * [fit] 为真时才缩放到这条轨迹：列表里的显示开关不抢视点，只有调用方判定
     * “它完全不在视野内”（见 `TrackViewport`）或用户点了“缩放到这条轨迹”才传 true。
     */
    suspend fun showTrack(
        trackId: String,
        points: List<GeoPoint>,
        levels: List<Int>,
        segmentStarts: List<Boolean> = emptyList(),
        fit: Boolean = true,
    ): Boolean {
        val layer = layerOf(trackId)
        val visible = layer.show(points, levels, segmentStarts)
        if (visible && fit) {
            fitPoints(layer.fitPoints())
        }
        return visible
    }

    /**
     * 记录中追加一个点。
     *
     * [trackId] 对应的层不存在时自动建一个：记录开始那一刻界面可能还没来得及 show，
     * 第一个点就得有位子放。
     */
    suspend fun appendTrackPoint(
        trackId: String,
        point: GeoPoint,
        level: Int,
        newSegment: Boolean = false,
    ) {
        layerOf(trackId).append(point, level, newSegment)
    }

    /** 清掉一条轨迹的叠加；不碰其它轨迹、要素图层与底图。 */
    fun clearTrack(trackId: String) {
        val layer = trackLayers.remove(trackId) ?: return
        layer.clear()
    }

    /** 清掉全部轨迹叠加（“关闭全部轨迹”）。 */
    fun clearTracks() {
        trackLayers.values.forEach { it.clear() }
        trackLayers.clear()
        // 共享层里可能还有“层已不在、图形残留”的情况（异常路径），一并清干净
        overlays.track.graphics.clear()
    }

    /** 取或建一条轨迹层，并把新层同步给 Compose。 */
    private fun layerOf(trackId: String): TrackLayer = trackLayers.getOrPut(trackId) {
        TrackLayer(trackId, scope, trackSpatialReference, overlays.track, overlays.marker)
    }

    /**
     * 标出被点中的轨迹点（圆环标志）。
     *
     * 标志与气泡是一对：气泡会跟着地图走，但“指哪一颗点”需要地图上有个锚点。
     * 轨迹没在显示、或索引越界时返回 false（调用方只需不显示标志，不必报错）。
     */
    fun highlightTrackPoint(trackId: String, pointIndex: Int): Boolean =
        trackLayers[trackId]?.showPointMarker(pointIndex) == true

    /** 收掉所有轨迹的选中点标志（同一时刻只有一个是“被点中”的）。 */
    fun clearTrackPointHighlight() {
        trackLayers.values.forEach { it.clearPointMarker() }
    }

    // ---- 量算 ----

    private val mutableMeasure = MutableStateFlow<MeasureState?>(null)

    /** 当前量算状态；null = 没在测量。界面据此显示数值卡片。 */
    val measure: StateFlow<MeasureState?> = mutableMeasure.asStateFlow()

    private val measurePoints = ArrayList<GeoPoint>()
    private var measureMode = MeasureMode.LENGTH

    /** 开始量算（长度 / 面积 / 经纬度），清掉上一次的点。 */
    fun startMeasure(mode: MeasureMode) {
        measureMode = mode
        measurePoints.clear()
        overlays.measure.graphics.clear()
        mutableMeasure.value = MeasureState(
            mode = mode,
            pointCount = 0,
            lengthMeters = 0.0,
            areaSquareMeters = 0.0,
            coordinate = null,
        )
    }

    /** 结束量算并清掉图形。 */
    fun stopMeasure() {
        measurePoints.clear()
        overlays.measure.graphics.clear()
        mutableMeasure.value = null
    }

    /**
     * 在地图上加一个量算点（屏幕坐标，dp 口径与点击事件一致）。
     *
     * 坐标转换在这里做：界面只知道自己被点了一下，不该再碰坐标系。
     * 经纬度模式是“换点”而不是“加点”——用户点哪儿就看哪儿，累计点数没有意义。
     */
    fun addMeasurePointAt(xDp: Float, yDp: Float) {
        if (mutableMeasure.value == null) {
            return
        }
        val view = proxy ?: return
        val point = view.screenToLocationOrNull(DoubleXY(xDp.toDouble(), yDp.toDouble())) ?: return
        val wgs = toWgs84(point) ?: return
        val geoPoint = GeoPoint(wgs.y, wgs.x)
        if (measureMode == MeasureMode.COORDINATE) {
            measurePoints.clear()
            measurePoints += geoPoint
            redrawMeasure()
            mutableMeasure.value = MeasureState(
                mode = measureMode,
                pointCount = 1,
                lengthMeters = 0.0,
                areaSquareMeters = 0.0,
                coordinate = geoPoint,
            )
            return
        }
        measurePoints += geoPoint
        redrawMeasure()
        val isArea = measureMode == MeasureMode.AREA
        mutableMeasure.value = MeasureState(
            mode = measureMode,
            pointCount = measurePoints.size,
            // 面积模式下长度按“闭合周长”算：用户看到的两条数才是同一个图形上的
            lengthMeters = if (isArea && measurePoints.size >= 3) {
                MeasureMath.pathLengthMeters(measurePoints + measurePoints.first())
            } else {
                MeasureMath.pathLengthMeters(measurePoints)
            },
            areaSquareMeters = if (isArea) {
                MeasureMath.polygonAreaSquareMeters(measurePoints)
            } else {
                0.0
            },
            coordinate = null,
        )
    }

    private fun redrawMeasure() {
        overlays.measure.graphics.clear()
        if (measurePoints.isEmpty()) {
            return
        }
        val marker = SimpleMarkerSymbol(
            SimpleMarkerSymbolStyle.Circle,
            Color(MEASURE_COLOR),
            MEASURE_MARKER_SIZE,
        ).apply {
            // 白圈：墨绿点压在卫星影像的绿地或深色水面上几乎认不出来（用户 2026-12-07 指出），
            // 加一圈白描边后在任何底图上都能被一眼找到
            outline = SimpleLineSymbol(
                SimpleLineSymbolStyle.Solid,
                Color(MEASURE_MARKER_OUTLINE_COLOR),
                MEASURE_MARKER_OUTLINE_WIDTH,
            )
        }
        measurePoints.forEach { point ->
            overlays.measure.graphics.add(
                Graphic(Point(point.longitude, point.latitude, trackSpatialReference), marker),
            )
        }
        if (measurePoints.size < 2) {
            return
        }
        val builder = PolylineBuilder(trackSpatialReference)
        measurePoints.forEach { builder.addPoint(it.longitude, it.latitude) }
        if (measureMode == MeasureMode.AREA) {
            // 闭合：面积要的是一个环，不闭合的话用户看到的“面”和算出来的面积对不上
            builder.addPoint(measurePoints.first().longitude, measurePoints.first().latitude)
            val outline = SimpleLineSymbol(SimpleLineSymbolStyle.Solid, Color(MEASURE_COLOR), MEASURE_LINE_WIDTH)
            val fill = SimpleFillSymbol(
                SimpleFillSymbolStyle.Solid,
                Color(MEASURE_FILL_COLOR),
                outline,
            )
            overlays.measure.graphics.add(Graphic(builder.toGeometry(), fill))
        } else {
            val line = SimpleLineSymbol(SimpleLineSymbolStyle.Solid, Color(MEASURE_COLOR), MEASURE_LINE_WIDTH)
            overlays.measure.graphics.add(Graphic(builder.toGeometry(), line))
        }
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
        locationDataSource = dataSource
        display.dataSource = dataSource
        applyLocationSymbols(display)
        display.showLocation = true
        display.showAccuracy = true
        // 圆点不再在“朝向箭头/圆点”之间切换：用户 2026-12-06 反馈这会闪，箭头只在导航模式有意义
        display.useCourseSymbolOnMovement = false
        // 与 MAUI 原版一致（MapBoard.MAUI/Mapping/MainMapView.cs 的 169~170 行）：跟随则逐帧跟，
        // 不是等圆点走到视野半径边缘才整屏跳一次
        display.wanderExtentFactor = 0f
        display.navigationPointHeightFactor = NAVIGATION_POINT_HEIGHT_FACTOR
        // autoPanMode 是只读的 StateFlow：订阅它才能知道 SDK 是否自己退出了跟随。
        // 用同一个私有方法维护，[refreshLocationDisplay] 重启期间会先停掉再重建。
        startFollowObserver(display)
        // 光把 dataSource 赋给已经启动的 display 不够：实测（2026-12-05 模拟器）蓝点一直不出现，
        // `display.mapLocation` 始终为 null，连“定位”都不动。原因是我们换数据源时 display 可能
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

    /**
     * 亮屏/回到前台后把蓝点重新拉起来。
     *
     * 熄屏只让地图渲染线程暂停（`MapView.onPause` 不碰 `LocationDisplay` 与数据源；实测熄屏
     * 期间数据源状态一直是 Started），恢复渲染后蓝点却停在那一刻：位置刷新没有跟上轨迹
     * （2026-12-09 小米14 实测：轨迹到 6 km，蓝点停在 4 km）。
     *
     * 做法是重启蓝点的数据源：桥会重新收集采样流，`shareIn(replay = 1)` 立刻给最后一颗，
     * 蓝点一次到位。`LocationDisplay` 本身没有 start/stop（200.8.3 只有 `dataSource` 与
     * `autoPanMode`），所以能动的只有数据源。
     *
     * 记录与否都执行：记录侧是独立订阅，重启蓝点不会打断它；不记录时蓝点同样该显示当前位置。
     * 熄屏期间不调用，所以不会在熄屏时把定位重新拉起来；现状与「熄屏不记录时断定位」的期望
     * 还有差距（数据源熄屏时不会自己停），已登记为遗留项，不在本批处理。
     */
    fun refreshLocationDisplay(recording: Boolean = false) {
        val display = locationDisplay ?: run {
            Timber.d("蓝点恢复：跳过（地图还没就绪）")
            return
        }
        val dataSource = locationDataSource ?: run {
            Timber.d("蓝点恢复：跳过（数据源还没接上）")
            return
        }
        // 串行化：新作业先等上一个跑完，避免两次 resume 在同一个数据源上交错 stop/start。
        // 用 join 而不是 cancel：取消可能正好落在 stop 与 start 之间，把数据源留在 Stopped。
        val previous = refreshJobs.lastOrNull()
        // LAZY + start()：作业一进来就注册进列表，detach 才取消得到它；immediate 分发下
        // 若先 launch 后入列表，协程体可能已经跑过 finally 的清理
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                previous?.join()
                runRefresh(display, dataSource, recording)
            } finally {
                currentCoroutineContext()[Job]?.let { refreshJobs.remove(it) }
            }
        }
        refreshJobs += job
        job.start()
    }

    /** [refreshLocationDisplay] 的主体：重启数据源、还原模式、记账。 */
    private suspend fun runRefresh(display: LocationDisplay, dataSource: LocationDataSource, recording: Boolean) {
        if (locationDisplay !== display || locationDataSource !== dataSource) {
            return
        }
        val status = dataSource.status.value
        // 首轮 start 没完成、或上一轮 stop 没结束：让状态机先走完，不在中间插一次 start
        if (status == LocationDataSourceStatus.Starting || status == LocationDataSourceStatus.Stopping) {
            Timber.d("蓝点恢复：跳过（数据源状态 %s）", status)
            return
        }
        // 重启会把 autoPanMode 打回 Off。先停镜像，免得这个 Off 被写成“用户关了跟随”、
        // 再经界面回灌把跟随关掉；模式本身记下来，结束时原样还原。
        val previousMode = display.autoPanMode.value
        followJob?.cancel()
        var ok = true
        if (status == LocationDataSourceStatus.Started) {
            try {
                // stop() 返回 Result：失败时它不抛异常，只回 failure，必须显式接住
                dataSource.stop().onFailure {
                    ok = false
                    Timber.w(it, "蓝点恢复：停止数据源失败")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ok = false
                Timber.w(e, "蓝点恢复：停止数据源抛异常")
            }
        }
        if (ok) {
            if (locationDisplay !== display) {
                return
            }
            try {
                dataSource.start().onFailure {
                    ok = false
                    Timber.w(it, "蓝点恢复：启动数据源失败")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ok = false
                Timber.w(e, "蓝点恢复：启动数据源抛异常")
            }
        }
        // 成败都要还原模式并重建镜像：跟随开关必须回到重启前的状态
        if (locationDisplay === display) {
            display.setAutoPanMode(previousMode)
            startFollowObserver(display)
        }
        if (ok) {
            locationRefreshes += 1
            Timber.i("蓝点恢复：第 %d 次重启（记录中=%s）", locationRefreshes, recording)
        } else {
            Timber.w("蓝点恢复：第 %d 次重启失败（记录中=%s）", locationRefreshes + 1, recording)
        }
    }

    /**
     * 重建 `autoPanMode` 的镜像收集器。
     *
     * 重启数据源会让 SDK 把模式打回 Off：若镜像还开着，这个 Off 会被写成“用户关了跟随”，
     * 界面再回灌一次就把跟随真关掉。所以 [refreshLocationDisplay] 重启期间先停掉它，
     * 模式还原之后再重建。
     */
    private fun startFollowObserver(display: LocationDisplay) {
        followJob?.cancel()
        followJob = scope.launch {
            display.autoPanMode.collect { mode ->
                mutableFollowEnabled.value = mode != LocationDisplayAutoPanMode.Off
            }
        }
    }

    /**
     * 把蓝点、朝向箭头、精度圈一起放大到默认值的 [LOCATION_SYMBOL_SCALE] 倍。
     *
     * 读 SDK 当前的默认符号再等比放大，而不是写死尺寸：默认值随 SDK 版本与屏幕密度变化，
     * 写死会出现“这个版本大了、下个版本又小了”。
     *
     * **为什么要按类型分派**：200.8.3 的 `defaultSymbol` 实际是 `PictureMarkerSymbol`（位图），
     * 而它的 `width/height` 默认是 0——0 的含义是“按位图原始尺寸渲染”，乘任何倍数还是 0。
     * A6 只处理了 `SimpleMarkerSymbol`，`as?` 遇到位图符号静默返回 null，于是“放大 1.5 倍”
     * 从来没生效过（2026-12-06 实测：倍率 1.0 与 1.5 的截图蓝点直径完全一样，都是 44px）。
     * 位图符号只能按“位图固有宽度 ÷ 屏幕密度 × 倍数”显式算出宽高。
     *
     * 三个符号一起放大是必须的：只放圆点、不放箭头，切换时尺寸会突变；精度圈不放，
     * 圈和点的大小关系会反过来说话。放大前后各记一行日志——那种“静默无效”的失败，
     * 不留痕就只能靠人盯着屏幕猜。
     */
    private fun applyLocationSymbols(display: LocationDisplay) {
        Timber.i(
            "定位符号（放大前）：default=%s acquiring=%s course=%s",
            describeSymbol(display.defaultSymbol),
            describeSymbol(display.acquiringSymbol),
            describeSymbol(display.courseSymbol),
        )
        display.defaultSymbol = scaleSymbol(display.defaultSymbol) ?: display.defaultSymbol
        display.acquiringSymbol = scaleSymbol(display.acquiringSymbol) ?: display.acquiringSymbol
        display.courseSymbol = scaleSymbol(display.courseSymbol) ?: display.courseSymbol
        (display.accuracySymbol as? SimpleFillSymbol)?.let { fill ->
            display.accuracySymbol = SimpleFillSymbol(
                fill.style,
                fill.color,
                (fill.outline as? SimpleLineSymbol)?.let { line ->
                    SimpleLineSymbol(line.style, line.color, line.width * LOCATION_SYMBOL_SCALE)
                },
            )
        }
        Timber.i(
            "定位符号（放大后）：default=%s acquiring=%s course=%s",
            describeSymbol(display.defaultSymbol),
            describeSymbol(display.acquiringSymbol),
            describeSymbol(display.courseSymbol),
        )
    }

    /** 按类型放大一个符号；复合符号逐子符号递归。认不出的类型返回 null，由调用方保留原值。 */
    private fun scaleSymbol(symbol: Symbol?): Symbol? = when (symbol) {
        is SimpleMarkerSymbol -> SimpleMarkerSymbol(
            symbol.style,
            symbol.color,
            symbol.size * LOCATION_SYMBOL_SCALE,
        ).apply { symbol.outline?.let { outline = it } }

        is PictureMarkerSymbol -> {
            val intrinsicPx = symbol.image?.intrinsicWidth ?: 0
            if (intrinsicPx <= 0) {
                null
            } else {
                // 位图固有宽度是像素，Esri 的宽高是 dp：不除密度会在 420dpi 上放大到三倍
                val baseDip = intrinsicPx / density
                symbol.apply {
                    width = baseDip * LOCATION_SYMBOL_SCALE
                    height = baseDip * LOCATION_SYMBOL_SCALE
                }
            }
        }

        // 认不出的子符号必须原样带回去：被 mapNotNull 剔掉等于悄悄改了蓝点的形状
        // （极端情况下整份复合符号空掉，蓝点直接看不见），与“认不出就保持原样”的口径相反
        is CompositeSymbol -> CompositeSymbol(symbol.symbols.map { scaleSymbol(it) ?: it })
        else -> null
    }

    /** 符号的一句话描述（类型 + 尺寸），日志里用它证明放大到底有没有落到 SDK 上。 */
    private fun describeSymbol(symbol: Symbol?): String = when (symbol) {
        null -> "null"
        is SimpleMarkerSymbol -> "SimpleMarker(size=${symbol.size})"
        is PictureMarkerSymbol -> "PictureMarker(${symbol.width}x${symbol.height}," +
            "image=${symbol.image?.intrinsicWidth}px)"

        is CompositeSymbol -> "Composite(" + symbol.symbols.joinToString("+") { describeSymbol(it) } + ")"
        else -> symbol::class.java.simpleName
    }

    /** 蓝点累计收到的定位颗数（诊断日志用，B2 的判据之一）。 */
    private var blueDotFixes = 0L

    /** 蓝点重启次数（[refreshLocationDisplay] 的诊断计数）。 */
    private var locationRefreshes = 0L

    /** 跟 [locationDisplay] 绑定的收集器；换 display 时整批取消，见 [attachLocationDisplay]。 */
    private val locationJobs = mutableListOf<Job>()

    /**
     * 跟随开关：开 = 地图跟着蓝点平移，关 = 不跟。
     *
     * 用户手动拖地图时 SDK 会自己退回 `Off`，界面上的开关要读 `autoPanMode` 的 StateFlow
     * 跟上这个变化，不能只信自己记的状态。
     *
     * 打开时**只在当前确实是 Off 时才切 Recenter**：长按定位选了“导航/指南针”之后，SDK 的
     * autoPanMode 已经是那一项、`followEnabled` 随之变真，界面把真值回灌进来时若无条件
     * 改成 Recenter，用户刚选的模式会被立刻顶掉（2026-12-05 复核发现）。
     */
    fun setFollowEnabled(enabled: Boolean) {
        if (!enabled) {
            setFollowMode(FollowMode.OFF)
            return
        }
        val mode = locationDisplay?.autoPanMode?.value
        if (mode == null || mode == LocationDisplayAutoPanMode.Off) {
            setFollowMode(FollowMode.RECENTER)
        }
    }

    /**
     * 切换跟随模式（原版长按“定位”的三项：定位 / 导航 / 指南针）。
     *
     * 三者都映射到 Esri 的 `autoPanMode`：跟随是 SDK 的行为，自己写平移循环会在手势、
     * 旋转、动画插入时打架。`Compass` 与 `Navigation` 的区别只在蓝点符号朝向与地图是否
     * 跟着转向，这些都由 SDK 负责。
     */
    fun setFollowMode(mode: FollowMode) {
        val display = locationDisplay ?: return
        display.setAutoPanMode(
            when (mode) {
                FollowMode.OFF -> LocationDisplayAutoPanMode.Off
                FollowMode.RECENTER -> LocationDisplayAutoPanMode.Recenter
                FollowMode.NAVIGATION -> LocationDisplayAutoPanMode.Navigation
                FollowMode.COMPASS -> LocationDisplayAutoPanMode.CompassNavigation
            },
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
        if (!isUsableFix(point)) {
            // 还没出第一颗点时 SDK 可能给原点：那不是“用户在哪”，不能把地图挪到零经度零纬度
            return false
        }
        val scale = lastScale.takeIf { it > 0.0 }
        return proxy?.setViewpointCenter(point, scale)?.isSuccess == true
    }

    /**
     * 定位点能不能用。
     *
     * 原点附近（±[ORIGIN_FALLBACK_METERS]）是“还没出点”时的兜底值：2026-12-12 小米14 上
     * 点“定位”没有反应正是因为拿它当成了有效位置；非有限坐标同样不算。
     */
    private fun isUsableFix(point: Point): Boolean {
        if (!point.x.isFinite() || !point.y.isFinite()) {
            return false
        }
        return abs(point.x) >= ORIGIN_FALLBACK_METERS || abs(point.y) >= ORIGIN_FALLBACK_METERS
    }

    suspend fun identifyTrack(xDp: Float, yDp: Float): TrackHit? {
        val view = proxy ?: return null
        if (trackLayers.isEmpty()) {
            return null
        }
        val tap = view.screenToLocationOrNull(DoubleXY(xDp.toDouble(), yDp.toDouble())) ?: run {
            // 坐标口径不对（dp/px 混用）时这里会是 null：先记一行，避免“点了没反应”查不出来
            Timber.w("轨迹点选：screenToLocation 返回 null（tap=%.0f,%.0f）", xDp, yDp)
            return null
        }
        val tapWgs = toWgs84(tap) ?: return null
        val tolerance = toleranceMeters(view, tap, xDp, yDp) ?: return null
        // 多条轨迹同时显示时，取“离点击点最近的那条上的最近点”：谁离手指近就是谁
        var best: Triple<String, Int, Double>? = null
        trackLayers.values.forEach { layer ->
            val hit = layer.nearest(tapWgs.y, tapWgs.x) ?: return@forEach
            val current = best
            if (current == null || hit.second < current.third) {
                best = Triple(layer.id, hit.first, hit.second)
            }
        }
        val hit = best ?: return null
        Timber.i(
            "轨迹点选：tap=(%.0f,%.0f) tol=%.3f nearest=%.3f track=%s index=%d",
            xDp,
            yDp,
            tolerance,
            hit.third,
            hit.first,
            hit.second,
        )
        if (hit.third > tolerance) {
            return null
        }
        // 只需要回索引与坐标：坐标由图层内部的点表回答，避免把点表整个复制出来
        return trackLayers[hit.first]?.hitAt(hit.second)
    }


    /** 把地图坐标投回 WGS84（轨迹点都是经纬度）。已经在地理坐标系时原样返回。 */
    private fun toWgs84(point: Point): Point? {
        val reference = point.spatialReference
        if (reference == null || reference.wkid == WGS84_WKID) {
            return point
        }
        return runCatching { GeometryEngine.projectOrNull(point, SpatialReference.wgs84()) }.getOrNull()
    }

    /**
     * 10dp 在这张地图上等于多少米。
     *
     * 用“点击点”与“向右偏 10dp 的点”两处的地理距离来量：不用 `unitsPerDip` 是因为
     * 它是 Web Mercator 单位，在高纬度与真实米差一个 `cos(lat)` 的系数，容差会跟着纬度漂。
     *
     * [xPx]/[yPx] 是**屏幕像素**，所以偏移量要先乘 [density]；乘完之后 10dp 在任何比例尺下
     * 都是手指视觉上的 10dp，与 `identify()` 交给 SDK 的 `Dp(10)` 同口径。
     */
    private fun toleranceMeters(view: MapViewProxy, tap: Point, xPx: Float, yPx: Float): Double? {
        val offsetPx = TOLERANCE_DP * density
        val edge = view.screenToLocationOrNull(DoubleXY((xPx + offsetPx).toDouble(), yPx.toDouble()))
            ?: return null
        val edgeWgs = toWgs84(edge) ?: return null
        val tapWgs = toWgs84(tap) ?: return null
        val tenDp = TrackMath.distanceMeters(tapWgs.y, tapWgs.x, edgeWgs.y, edgeWgs.x)
        // 放大到 1:200 这种比例尺时 10dp 只有 0.2 米，比手指的落点误差还小——线宽才 4dp，
        // 用户几乎不可能点中。给一个 1 米的下限：视觉上仍然只是“贴着线点”，
        // 但不会因为比例尺太大而永远弹不出气泡（设备实测踩过）。
        return maxOf(tenDp, TOLERANCE_MIN_METERS)
    }

    // ---- 内部 ----

    /**
     * 缩放到一条轨迹的范围（F11：打开一条历史轨迹要能立刻看见它）。
     *
     * 包围盒在 WGS84 上算，再经 [toMapExtent] 投到地图坐标系——与 [zoomToLayer] 同一条路，
     * 不赌 `setViewpointGeometry` 自己会不会投影。失败只记日志：缩放失败不该让轨迹画不出来。
     */
    private suspend fun fitPoints(points: List<GeoPoint>) {
        if (points.size < 2) {
            // 一个点没有“范围”，缩放只会把地图顶到最大比例尺
            return
        }
        // points 已经是“点最多的那一段”（见 TrackLayer.fitPoints）：跨来源的假点会把
        // 包围盒撑到整个地球，打开一条轨迹时地图一张开就是世界地图
        val fitPoints = points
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
            viewpoints.rememberForNextView(
                MapViewExtent(
                    projected.xMin,
                    projected.yMin,
                    projected.xMax,
                    projected.yMax,
                    WEB_MERCATOR_WKID,
                    3857,
                ),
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

    /**
     * 改一个图层的符号颜色（[key] 为空改默认符号，否则改该分类值的符号）。
     *
     * 直接改 `layer.renderer` 是不行的：Esri 的渲染器是只读对象，改完要整份重建，
     * 所以这里改的是我们的配置副本（`LayerEntry.info`）再走一次 [applyStyle]。
     */
    fun setSymbolColor(id: LayerId, argb: Int, key: String?) {
        restyle(id) { info ->
            val color = MbColor(argb)
            val renderer = info.renderer
            if (key == null) {
                val symbol = (renderer.defaultSymbol ?: SymbolInfo()).copy(
                    fillColor = color,
                    lineColor = color,
                )
                info.copy(renderer = renderer.copy(defaultSymbol = symbol))
            } else {
                val symbols = renderer.symbols.toMutableMap()
                symbols[key] = (symbols[key] ?: SymbolInfo()).copy(fillColor = color, lineColor = color)
                info.copy(renderer = renderer.copy(symbols = symbols))
            }
        }
    }

    /**
     * 改标注：开关、字段、字号。关标注就是清空 `labels`，与桌面写盘口径一致。
     *
     * 打开标注但既没选字段、也没有旧表达式时**保持原配置**：硬写一条空表达式会变成
     * `Labels: []`，而界面开关停在“开”，两边对不上（复核指出）。
     */
    fun setLabels(id: LayerId, enabled: Boolean, field: String?, fontSize: Double?) {
        restyle(id) { info ->
            if (!enabled) {
                info.copy(labels = emptyList())
            } else {
                val base = info.labels.firstOrNull()
                val expression = field?.let { "\$feature.$it" } ?: base?.expression
                if (expression.isNullOrBlank()) {
                    info
                } else {
                    info.copy(
                        labels = listOf(
                            (base ?: LabelInfo()).copy(
                                expression = expression,
                                fontSize = fontSize ?: base?.fontSize ?: LabelInfo().fontSize,
                            ),
                        ),
                    )
                }
            }
        }
    }

    /** 当前生效的图层配置副本（改完样式后界面要拿它刷新面板）。 */
    fun infoFor(id: LayerId): LayerInfo? = metas[id.value]?.info

    /** 统一的“改配置再重建样式”入口；图层不存在时静默跳过。 */
    private fun restyle(id: LayerId, transform: (LayerInfo) -> LayerInfo) {
        val entry = metas[id.value] ?: return
        val layer = layers[id.value] ?: return
        val updated = entry.copy(info = transform(entry.info))
        metas[id.value] = updated
        scope.launch {
            withContext(Dispatchers.Main) { applyStyle(updated, layer) }
        }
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

    // 字段类型映射只有 EsriAttributeMapper 一份：以前这里另有一份同样内容的 when，
    // 改了一处、另一处没改就会“测试过了但线上没生效”
    private fun toAttributeType(field: Field): AttributeFieldType =
        EsriAttributeMapper.toFieldType(field.fieldType)

    private companion object {
        /** identify 的容差（dp），与现版一致。 */
        const val TOLERANCE_DP = 10f

        /** 点轨迹的容差下限（米）：见 `toleranceMeters` 的说明。 */
        const val TOLERANCE_MIN_METERS = 1.0
        const val LOAD_TIMEOUT_MILLIS = 5_000L
        const val DEFAULT_PADDING = 32.0

        /**
         * 恢复视点时的内边距：**必须是 0**。
         *
         * 恢复的输入是上一帧的“可见范围”，而 `setViewpointGeometry` 会把几何“带留白装进
         * 视图”；再留一次白，恢复后的可见范围必然比原值大、比例尺必然变小（A2 清单 B15
         * 实测约 7%）。以前每次启动只发生一次，现在每次视图换代都要恢复，反复累积下来，
         * 几次旋屏就接近世界范围——正是本批要消灭的现象。零内边距才是“原样放回去”。
         */
        const val RESTORE_PADDING = 0.0

        /** 未出点时的原点兜底值：落在这个半径内一律当成“还没有定位”。 */
        const val ORIGIN_FALLBACK_METERS = 1.0
        const val SUMMARY_FIELD_COUNT = 20
        const val WEB_MERCATOR_WKID = 102100

        /** WGS84 的 wkid：轨迹点与 GPX 都用它。 */
        const val WGS84_WKID = 4326

        /** 把轨迹缩放进视野时四周留的边距（dp），别让线贴着屏幕边。 */
        const val TRACK_FIT_PADDING = 24.0

        /** 蓝点定位日志的抽样间隔：每秒一颗，每 30 颗记一行就足够看出“有没有在动”。 */
        const val BLUE_DOT_LOG_EVERY = 30L

        /**
         * 蓝点符号的放大倍数（相对 SDK 默认值）。
         *
         * 用户 2026-12-06 的要求是“比现在看到的大 1.5 倍”；实测发现 A6 的放大从未生效过
         * （见 [applyLocationSymbols]），所以 1.5 就是那个“1.5 倍”——不是再叠一层。
         */
        const val LOCATION_SYMBOL_SCALE = 1.5f

        /** 导航模式里蓝点的高度比例：0.4 = 偏下 40%，与 MAUI 原版一致。 */
        const val NAVIGATION_POINT_HEIGHT_FACTOR = 0.4f

        /** 轨迹叠加层的固定名字：诊断与截图对比时按它认层。 */
        const val TRACK_OVERLAY_ID = "track"

        /** 选中点标志层：排在轨迹层之后，保证圆环压在线上。 */
        const val TRACK_MARKER_OVERLAY_ID = "track-marker"

        /** 量算叠加层的名字（与轨迹层分开）。 */
        const val MEASURE_OVERLAY_ID = "measure"

        /** 量算图形的主色：品牌墨绿；面用它的低透明度填充。 */
        const val MEASURE_COLOR = 0xFF1D8348.toInt()
        const val MEASURE_FILL_COLOR = 0x331D8348

        const val MEASURE_MARKER_SIZE = 9f

        /** 量算点的白圈：只靠墨绿圆点，在绿地/水面上分不出来。 */
        const val MEASURE_MARKER_OUTLINE_COLOR = 0xFFFFFFFF.toInt()
        const val MEASURE_MARKER_OUTLINE_WIDTH = 2.5f

        const val MEASURE_LINE_WIDTH = 3f
    }
}

/** `Iterator` 没有现成的“取第一个”，又不值得为它引序列。 */
private fun <T> Iterator<T>.nextOrNull(): T? = if (hasNext()) next() else null













