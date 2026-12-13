package com.fshake.mapboard.data.map

import com.arcgismaps.geometry.Point
import com.arcgismaps.geometry.SpatialReference
import com.arcgismaps.location.CustomLocationDataSource
import com.arcgismaps.location.Location as EsriLocation
import com.arcgismaps.mapping.ArcGISMap
import com.arcgismaps.mapping.view.GraphicsOverlay
import com.arcgismaps.mapping.view.LocationDisplay
import com.arcgismaps.toolkit.geoviewcompose.MapViewProxy
import com.fshake.mapboard.contract.layers.MapViewExtent
import com.fshake.mapboard.data.location.TrackDebugProvider
import com.fshake.mapboard.domain.AppDispatchers
import com.fshake.mapboard.domain.model.GeoPoint
import com.fshake.mapboard.domain.model.LayerEntry
import com.fshake.mapboard.contract.layers.LayerInfo
import com.fshake.mapboard.domain.model.LayerId
import com.fshake.mapboard.domain.model.LocationSample
import com.fshake.mapboard.domain.model.MeasureMode
import com.fshake.mapboard.domain.model.MeasureState
import com.fshake.mapboard.domain.model.ProjectState
import com.fshake.mapboard.domain.model.TrackSessionState
import com.fshake.mapboard.domain.repo.FollowMode
import com.fshake.mapboard.domain.repo.IdentifyHit
import com.fshake.mapboard.domain.repo.LocationSource
import com.fshake.mapboard.domain.repo.MapRepository
import com.fshake.mapboard.domain.repo.TrackHit
import com.fshake.mapboard.domain.repo.TrackRepository
import com.fshake.mapboard.domain.track.BestFixFilter
import com.fshake.mapboard.domain.track.TrackMath
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * [MapRepository] 的实现：把领域调用转给 [MapRuntime]，并向 `:app` 暴露 MapView 需要的东西。
 *
 * 之所以要暴露 `arcGISMap`、[attachProxy]、[takeOverlays] 与 [attachLocationDisplay]，
 * 是因为 Compose 的 `MapView` 必须拿到地图对象、代理、叠加层列表与定位显示；这几样离不开
 * Esri 类型，只能留在 `:app` 与 `:data` 的交界处。
 */
@Singleton
class MapRepositoryImpl @Inject constructor(
    private val runtime: MapRuntime,
    private val location: LocationSource,
    private val track: TrackRepository,
    private val dispatchers: AppDispatchers,
) : MapRepository {

    val arcGISMap: ArcGISMap get() = runtime.arcGISMap

    /**
     * 当前地图对象的可订阅版本（数据层内部用）。
     *
     * **界面不要订阅它**：换图只发生在 [prepareMapForActivity] 里，由界面在组合开头取一次
     * 返回值；界面再订阅这个流，旧窗口那套组合就会拿到新地图并对着自己的 `MapView` 再
     * `setMap` 一次，抛 `ObjectAlreadyOwnedException`（2026-12-08 的崩溃）。
     */
    val map: StateFlow<ArcGISMap> get() = runtime.map

    /** Activity 重建时在组合之前换一张地图（见 `MapRuntime.prepareMapForActivity`）。 */
    fun prepareMapForActivity(token: Int): ArcGISMap = runtime.prepareMapForActivity(token)


    /**
     * 取本次视图用的一套叠加层（轨迹 + 标志 + 量算），交给 Compose 的
     * `MapView(graphicsOverlays = …)`。
     *
     * 必须在新 `MapView` 组合之前取，而且**每次取都是一套新的**：`GraphicsOverlay` 只能挂在
     * 一个 `MapView` 上，上一套可能还归旧视图所有（见 `MapRuntime.takeOverlays`）。
     */
    fun takeOverlays(): List<GraphicsOverlay> = runtime.takeOverlays()

    /**
     * 定位源桥（采样流 → Esri 的 `LocationDisplay`）。
     *
     * 惰性构造：这一步会创建 Esri 原生对象，而本单例在冷启动建地图时就会被创建；
     * 推到第一次真正接 `LocationDisplay`（Compose 渲染完地图之后）再做，启动路径少一次原生调用。
     */
    private val locationBridge: LocationDisplayBridge by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        LocationDisplayBridge(location, track, dispatchers)
    }

    /** 挂上地图视图，返回视图编号（销毁时凭它认领，见 [detachView]）。 */
    fun attachProxy(proxy: MapViewProxy, density: Float): Int = runtime.attachProxy(proxy, density)

    /** 视图销毁：放掉代理，允许下一个视图继续用同一张地图；编号不一致的旧视图会被忽略。 */
    fun detachView(epoch: Int) {
        runtime.detachView(epoch)
    }

    /**
     * 挂上编辑器。
     *
     * `GeometryEditor` 必须在 `MapView` 上挂载才接管手势，而 `MapView` 只在 Compose 里存在，
     * 所以由界面 `remember` 出来、经这里交给 `:data`——与 `LocationDisplay` 同一条先例。
     */
    fun attachGeometryEditor(editor: com.arcgismaps.mapping.view.geometryeditor.GeometryEditor?) {
        runtime.attachGeometryEditor(editor)
    }

    /** 断开编辑器；只在这个编辑器仍属于当前视图时才断（旧视图的销毁不会清掉新视图的）。 */
    fun detachGeometryEditor(editor: com.arcgismaps.mapping.view.geometryeditor.GeometryEditor) {
        runtime.detachGeometryEditor(editor)
    }

    /** 地图范围变化时由 Compose 侧回填，用于保存视点。 */
    fun updateViewpoint(extent: MapViewExtent?) {
        runtime.updateViewpoint(extent)
    }

    /** 比例尺回填，缩放按钮按它算目标比例尺。 */
    fun updateScale(scale: Double) {
        runtime.updateScale(scale)
    }

    /**
     * 把 Compose 侧 `rememberLocationDisplay` 出来的 [display] 接上我们的定位源。
     *
     * `LocationDisplay` 是 Esri 类型，进不了 `:domain` 的接口，所以与 `arcGISMap` 一样
     * 走具体实现。
     */
    fun attachLocationDisplay(display: LocationDisplay) {
        runtime.attachLocationDisplay(display, locationBridge.dataSource)
    }

    /**
     * 亮屏/回到前台后把蓝点重新拉起来，见 [MapRuntime.refreshLocationDisplay]。
     *
     * 熄屏时地图渲染暂停，蓝点会停在离开时的位置；不补这一下，用户亮屏后要等走几步才看到
     * 自己“跳”到当前位置（2026-12-09 小米14 实测）。
     */
    fun refreshLocationDisplay(recording: Boolean) {
        runtime.refreshLocationDisplay(recording)
    }

    /** 跟随开关：开 = 地图跟着蓝点平移（Esri 的 autoPanMode），关 = 不跟。 */
    fun setFollowEnabled(enabled: Boolean) {
        runtime.setFollowEnabled(enabled)
    }

    override fun setFollowMode(mode: FollowMode) {
        runtime.setFollowMode(mode)
    }

    /** “定位”按钮：把视点挪到蓝点；还没有蓝点时返回 false。 */
    suspend fun centerOnLocation(): Boolean = runtime.centerOnLocation()

    /** 当前量算状态；null = 没在测量。 */
    val measure: StateFlow<MeasureState?> get() = runtime.measure

    fun startMeasure(mode: MeasureMode) {
        runtime.startMeasure(mode)
    }

    fun stopMeasure() {
        runtime.stopMeasure()
    }

    /** 在地图上加一个量算点（屏幕坐标，dp 口径与点击事件一致）。 */
    fun addMeasurePoint(xDp: Float, yDp: Float) {
        runtime.addMeasurePointAt(xDp, yDp)
    }

    override suspend fun loadLayers(state: ProjectState): List<LayerEntry> = runtime.loadLayers(state)

    override fun setLayerVisible(id: LayerId, visible: Boolean) {
        runtime.setVisible(id, visible)
    }

    override suspend fun applyLayerOrder(ids: List<LayerId>) {
        runtime.applyLayerOrder(ids)
    }

    override suspend fun removeLayer(id: LayerId): Boolean = runtime.deleteLayer(id)

    override fun setSymbolColor(id: LayerId, argb: Int, key: String?) {
        runtime.setSymbolColor(id, argb, key)
    }

    override fun setLabels(id: LayerId, enabled: Boolean, field: String?, fontSize: Double?) {
        runtime.setLabels(id, enabled, field, fontSize)
    }

    override fun layerInfo(id: LayerId): LayerInfo? = runtime.infoFor(id)

    override suspend fun zoomToLayer(id: LayerId): Boolean = runtime.zoomToLayer(id)

    override suspend fun zoomToVisibleLayers(): Boolean = runtime.zoomToVisibleLayers()

    override suspend fun zoomToViewpoint(extent: MapViewExtent): Boolean = runtime.zoomToViewpoint(extent)

    override suspend fun zoomBy(factor: Double): Boolean = runtime.zoomBy(factor)

    override fun setMaxScale(value: Double) {
        runtime.setMaxScale(value)
    }

    override suspend fun identify(xDp: Float, yDp: Float): IdentifyHit? = runtime.identify(xDp, yDp)

    override suspend fun identifyTrack(xDp: Float, yDp: Float): TrackHit? = runtime.identifyTrack(xDp, yDp)

    override suspend fun locateFeature(layerId: LayerId, objectId: Long): IdentifyHit? =
        runtime.locateFeature(layerId, objectId)

    override suspend fun selectFeatures(layerId: LayerId, where: String?): Int =
        runtime.selectFeaturesWhere(layerId, where)

    override fun clearSelection() {
        runtime.clearSelection()
    }

    /**
     * 重建轨迹叠加层。
     *
     * 调用方可能是后台协程（停止记录后回到面板、打开历史轨迹），而叠加层只能在主线程动，
     * 所以在这里切一次主线程；`AppDispatchers.main` 默认是 `Main.immediate`，已经在主线程
     * 时不会额外调度。
     */
    override suspend fun showTrack(
        trackId: String,
        points: List<GeoPoint>,
        levels: List<Int>,
        segmentStarts: List<Boolean>,
        fit: Boolean,
    ): Boolean = withContext(dispatchers.main) {
        runtime.showTrack(trackId, points, levels, segmentStarts, fit)
    }

    /** 记录中追加一个点；同 [showTrack] 的理由切主线程。 */
    override suspend fun appendTrackPoint(
        trackId: String,
        point: GeoPoint,
        level: Int,
        newSegment: Boolean,
    ) {
        withContext(dispatchers.main) { runtime.appendTrackPoint(trackId, point, level, newSegment) }
    }

    /**
     * 标出被点中的轨迹点。
     *
     * 和 [showTrack] 一样要切主线程：调用方多半刚从 IO 线程回来（查轨迹点详情走的是
     * `store.points`，会切到 IO），而 `GraphicsOverlay` 只能在主线程改。
     */
    override suspend fun highlightTrackPoint(trackId: String, pointIndex: Int): Boolean =
        withContext(dispatchers.main) { runtime.highlightTrackPoint(trackId, pointIndex) }

    /** 收掉选中点标志；同 [highlightTrackPoint] 的理由切主线程。 */
    override suspend fun clearTrackPointHighlight() {
        withContext(dispatchers.main) { runtime.clearTrackPointHighlight() }
    }

    override suspend fun clearTrack(trackId: String) {
        withContext(dispatchers.main) { runtime.clearTrack(trackId) }
    }

    /** 缩放到某一条已显示的轨迹（多条同时显示时，点某一行只缩放到那一条）。 */
    override suspend fun clearTracks() {
        withContext(dispatchers.main) { runtime.clearTracks() }
    }

    override val followEnabled: StateFlow<Boolean> get() = runtime.followEnabled

    override suspend fun currentViewpoint(): MapViewExtent? = runtime.currentViewpoint()

    override fun clear() {
        runtime.clearLayers()
    }
}

/**
 * 把 [LocationSource] 的采样流接到 Esri 的 `LocationDisplay` 上。
 *
 * 为什么用 [CustomLocationDataSource] 而不是 `SystemLocationDataSource`：后者自己挑 provider
 * （优先 fused），做不了三路兜底（D91 的教训），而且会让蓝点与记录读到两份不同的数据。
 * 这里复用记录用的同一个 [LocationSource]，蓝点到哪儿、轨迹点就在哪儿。
 *
 * 生命周期：`CustomLocationDataSource` 在 `start()` 之后调用 `createLocationProvider` 并收集
 * 这条流，`stop()` 时取消收集、注销 `LocationManager` 监听。它**不会**因为屏幕关掉而自己停
 * （2026-12-09 实测：熄屏期间 `蓝点数据源状态` 始终是 Started）；熄屏只是让地图渲染线程暂停，
 * 蓝点的位置刷新随之停在那一刻，所以亮屏后要由 `MapRuntime.refreshLocationDisplay` 显式重启
 * 数据源（`MapScreen` 的 `ON_RESUME`），否则蓝点停在离开时的位置、轨迹却已到最新。
 * 记录由 `TrackRepositoryImpl` 自己的收集协程独立进行，两者互不绑架。
 */
internal class LocationDisplayBridge(
    private val location: LocationSource,
    private val track: TrackRepository,
    private val dispatchers: AppDispatchers,
) {

    /**
     * 记录中“最近一个可信的位置”。
     *
     * 蓝点为什么要借它：原始采样流里可能有另一个来源在几千公里外报的静态点（模拟器实测
     * `fused` 一直报加州），蓝点跟着它就永远停在加州——记录本身有采点策略挡着，蓝点没有。
     * 记录中就用仓储已经接受的点当锚点，离锚点 1 km 以外的采样不显示；不在记录时锚点为
     * null、原样显示（真机只有一套真实 provider，不需要这层）。
     */
    @Volatile
    private var trusted: GeoPoint? = null

    init {
        // 记录结束时把锚点清掉：否则用户停掉记录后再走，蓝点会被钉在最后一点上
        CoroutineScope(SupervisorJob() + dispatchers.io).launch {
            track.session.collect { state ->
                if (state !is TrackSessionState.Recording && state !is TrackSessionState.Stopping) {
                    trusted = null
                }
            }
        }
        CoroutineScope(SupervisorJob() + dispatchers.io).launch {
            track.acceptedPoint.filterNotNull().collect { point ->
                trusted = GeoPoint(point.latitude, point.longitude)
            }
        }
    }

    /** 丢掉“与可信锚点相距上千米”的采样：那是另一个来源在胡说，不是人在瞬移。 */
    private fun Flow<LocationSample>.dropTeleports(): Flow<LocationSample> = filter { sample ->
        val anchor = trusted ?: return@filter true
        TrackMath.distanceMeters(anchor.latitude, anchor.longitude, sample.latitude, sample.longitude) <=
            DISPLAY_TELEPORT_LIMIT_M
    }

    /**
     * 蓝点最近一次“通过优选”的采样。
     *
     * 为什么需要它：`CustomLocationDataSource` 每次 `start()` 都会新建一个 `LocationProvider`，
     * 也就是重新收集一次冷流——而 `AndroidLocationSource` 的共享流带 `replay = 1`，新的优选器
     * 立刻会收到**上一颗原始采样**（可能是被压制的 `fused`）。优选器从零开始时没有历史，
     * 这一颗会被无条件放行，蓝点先跳到它、下一颗 `gps` 再跳回来；亮屏后 `refreshLocationDisplay`
     * 重启数据源（`MapScreen` 的 `ON_RESUME`）正是这条路径。
     *
     * 所以新优选器先用它“续上一次判断”：时间基准接上（同刻的重放被当重复丢掉）、
     * “谁在供数”也接上（被压制来源的重放仍被判为越位）。
     */
    @Volatile
    private var lastAcceptedFix: LocationSample? = null

    /**
     * 蓝点只吃“优选后的修正”（[BestFixFilter]）。
     *
     * 上游是记录用的合并流，多路 provider 交替上报，直接喂给 Esri 的 `LocationDisplay` 就会
     * 出现圆点横跳、精度圈忽大忽小、朝向箭头闪。优选器里是**与采点策略同一套来源粘滞**
     * （`SourceStickiness`）：优先级最高的来源还在报点时，别的来源不给蓝点。2026-12-12 小米14
     * 上“蓝点还在抽动”就是因为蓝点侧少了这条规则——它的 `fused` 是网络定位，和 `gps` 交替上榜。
     * 优选器每收集一次新建一个（display 每次 start 都是新的 `LocationProvider`），所以要用
     * [lastAcceptedFix] 把上一轮的状态续上。
     */
    private fun Flow<LocationSample>.selectStableFixes(): Flow<LocationSample> {
        // 注入器的 provider 名要排在 gps 前面，否则模拟器上蓝点会跟着那个固定的错误坐标走
        val pick = BestFixFilter(preferredProviders = listOf(TrackDebugProvider.SIMULATED))
        lastAcceptedFix?.let { previous -> pick.accept(previous) }
        return filter { sample ->
            val accepted = pick.accept(sample)
            if (accepted) {
                lastAcceptedFix = sample
            }
            accepted
        }
    }

    val dataSource: CustomLocationDataSource = CustomLocationDataSource {
        object : CustomLocationDataSource.LocationProvider {
            /**
             * 每次 display 启动都会重新收集这条冷流：注册监听发生在收集时，
             * 所以“蓝点又开始动了”与“系统定位真的重新注册了”是同一件事。
             *
             * [catch] 是必须的：定位总开关被关掉时 `AndroidLocationSource` 用异常关闭流
             * （记录侧靠它映射成 `TrackError`），而这里没有上层去接——异常会落进 Esri 的
             * 收集协程，最终冒到线程的未捕获处理器上变成崩溃。蓝点停在原地、记一条日志即可。
             */
            override val locations: Flow<EsriLocation> = location.samples()
                .dropTeleports()
                .selectStableFixes()
                .map { sample -> sample.toEsriLocation() }
                .catch { error -> Timber.w(error, "定位流中断，蓝点停止更新") }
                .flowOn(dispatchers.io)

            /** 朝向由蓝点自己的符号画，不需要额外的航向流。 */
            override val headings: Flow<Double> = emptyFlow()
        }
    }
}

/**
 * 蓝点允许偏离“可信锚点”的最大距离。
 *
 * 取 1 km：正常步行/骑车的两颗采样绝不会差这么远，而另一个来源报错时通常是几千公里。
 */
private const val DISPLAY_TELEPORT_LIMIT_M = 1_000.0

/**
 * 领域采样 → Esri 定位点。
 *
 * 可空字段一律给 0.0，不猜值：Esri 用 0 表示“这个量没有”，用猜出来的速度/朝向
 * 反而会让蓝点自己漂。垂直精度领域层不采集，同样给 0。
 */
private fun LocationSample.toEsriLocation(): EsriLocation = EsriLocation.create(
    // Point 的 x 是经度、y 是纬度（与 PolylineBuilder.addPoint(lon, lat) 同一个口径）。
    // 写反了不会报错，只是蓝点跑到 y=120 的非法纬度上——地图上什么也看不见。
    Point(longitude, latitude, SpatialReference.wgs84()),
    (accuracyMeters ?: 0f).toDouble(),
    0.0,
    speedMps ?: 0.0,
    bearingDegrees ?: 0.0,
    false,
    timeUtc,
    emptyMap<String, Any>(),
)


