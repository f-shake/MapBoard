package com.fshake.mapboard.ui.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arcgismaps.mapping.ArcGISMap
import com.arcgismaps.mapping.view.LocationDisplay
import com.arcgismaps.mapping.view.geometryeditor.GeometryEditor
import com.fshake.mapboard.R
import com.fshake.mapboard.contract.layers.MapViewExtent
import com.fshake.mapboard.data.map.MapRepositoryImpl
import com.fshake.mapboard.domain.attribute.AttributeValue
import com.fshake.mapboard.domain.model.AttributeTarget
import com.fshake.mapboard.domain.query.FeatureQuery
import com.fshake.mapboard.domain.query.QueryWhereBuilder
import com.fshake.mapboard.domain.model.ImportProgress
import com.fshake.mapboard.domain.model.ImportSource
import com.fshake.mapboard.domain.model.ImportStage
import com.fshake.mapboard.domain.model.LayerEntry
import com.fshake.mapboard.domain.model.LayerGroups
import com.fshake.mapboard.domain.model.LayerId
import com.fshake.mapboard.domain.model.MapSnapshot
import com.fshake.mapboard.domain.model.MeasureMode
import com.fshake.mapboard.domain.model.ProjectState
import com.fshake.mapboard.contract.layers.LayersJsonPatcher.Patch as LayersPatch
import com.fshake.mapboard.domain.model.MapSettings
import com.fshake.mapboard.domain.map.ViewpointRules
import com.fshake.mapboard.domain.repo.BasemapRepository
import com.fshake.mapboard.domain.repo.ExportRepository
import com.fshake.mapboard.domain.repo.ExportResult
import com.fshake.mapboard.domain.repo.FeatureRepository
import com.fshake.mapboard.domain.repo.FollowMode
import com.fshake.mapboard.domain.repo.ImportResult
import com.fshake.mapboard.domain.repo.MapRepository
import com.fshake.mapboard.domain.repo.ProjectLoadResult
import com.fshake.mapboard.domain.repo.ProjectRepository
import com.fshake.mapboard.domain.repo.SettingsRepository
import com.fshake.mapboard.domain.repo.TrackHit
import com.fshake.mapboard.domain.repo.EditRepository
import com.fshake.mapboard.domain.repo.EditResult
import com.fshake.mapboard.domain.repo.AttributeLoadResult
import com.fshake.mapboard.domain.repo.AttributePageResult
import com.fshake.mapboard.domain.usecase.CancelEditUseCase
import com.fshake.mapboard.domain.usecase.DeleteFeatureUseCase
import com.fshake.mapboard.domain.usecase.EditableLayersUseCase
import com.fshake.mapboard.domain.usecase.LoadAttributesUseCase
import com.fshake.mapboard.domain.usecase.RedoEditUseCase
import com.fshake.mapboard.domain.usecase.SaveAttributesUseCase
import com.fshake.mapboard.domain.usecase.SaveEditUseCase
import com.fshake.mapboard.domain.usecase.StartDrawUseCase
import com.fshake.mapboard.domain.usecase.StartEditGeometryUseCase
import com.fshake.mapboard.domain.usecase.UndoEditUseCase
import com.fshake.mapboard.domain.usecase.ImportPackageUseCase
import com.fshake.mapboard.domain.usecase.LoadProjectUseCase
import com.fshake.mapboard.domain.usecase.SetGroupVisibilityUseCase
import com.fshake.mapboard.domain.usecase.SetLayerVisibilityUseCase
import com.fshake.mapboard.domain.usecase.ZoomToLayersUseCase
import com.fshake.mapboard.ui.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * 主地图的状态与动作。
 *
 * 唯一的 Esri 依赖是 [mapRepository] 的具体实现——只为拿到 `arcGISMap` 与绑定 `MapViewProxy`，
 * 其余业务调用都走领域接口。
 */
/** 整包导出的结果：文案 + 落盘路径（路径给“分享”用，私有目录从文件管理器打不开）。 */
data class PackageExport(val message: String, val path: String?)

@HiltViewModel
class MapViewModel @Inject constructor(
    private val projectRepository: ProjectRepository,
    private val mapRepository: MapRepository,
    private val mapViewBinding: MapRepositoryImpl,
    private val settingsRepository: SettingsRepository,
    private val basemapRepository: BasemapRepository,
    private val featureRepository: FeatureRepository,
    private val editRepository: EditRepository,
    private val exportRepository: ExportRepository,
) : ViewModel() {

    private val loadProject = LoadProjectUseCase(projectRepository, mapRepository)
    private val importUseCase = ImportPackageUseCase(projectRepository, mapRepository)
    private val setLayerVisible = SetLayerVisibilityUseCase(mapRepository)
    private val setGroupVisible = SetGroupVisibilityUseCase(mapRepository)
    private val zoomToLayers = ZoomToLayersUseCase(mapRepository)

    // ---- 编辑（A5） ----
    private val editableLayersUseCase = EditableLayersUseCase(editRepository)
    private val startDrawUseCase = StartDrawUseCase(editRepository)
    private val startEditGeometryUseCase = StartEditGeometryUseCase(editRepository)
    private val saveEditUseCase = SaveEditUseCase(editRepository)
    private val cancelEditUseCase = CancelEditUseCase(editRepository)
    private val deleteFeatureUseCase = DeleteFeatureUseCase(editRepository)
    private val undoEditUseCase = UndoEditUseCase(editRepository)
    private val redoEditUseCase = RedoEditUseCase(editRepository)
    private val loadAttributesUseCase = LoadAttributesUseCase(editRepository)
    private val saveAttributesUseCase = SaveAttributesUseCase(editRepository)

    private val _state = MutableStateFlow(MapUiState())
    val state: StateFlow<MapUiState> = _state.asStateFlow()

    /** 当前工程的完整状态（可见性、顺序、分组都来自 layers.json），界面只需要 UiState。 */
    private var project: ProjectState = ProjectState.NONE

    /**
     * 跟随蓝点的真实状态（SDK 的 `autoPanMode` 镜像）。
     *
     * 界面用它把“用户拖了一下地图、SDK 自己退出跟随”这件事同步回开关。
     */
    val followEnabled: StateFlow<Boolean> get() = mapRepository.followEnabled

    init {
        bootstrap()
    }

    /** 挂上地图视图，返回视图编号；销毁时把它交回 [onViewDetached]，旧视图才不会误清新视图。 */
    fun attachProxy(proxy: com.arcgismaps.toolkit.geoviewcompose.MapViewProxy, density: Float): Int =
        mapViewBinding.attachProxy(proxy, density)

    /**
     * 把 Compose 侧创建出来的 [LocationDisplay] 接上定位数据源。
     *
     * `LocationDisplay` 只能在 `MapView` 组件那一层 `rememberLocationDisplay` 出来，
     * 而 `:domain` 不认识 Esri 类型，所以这里与 `arcGISMap`/`attachProxy` 一样，
     * 走具体实现（`MapRepositoryImpl`）而不走接口。
     */
    fun attachLocationDisplay(display: LocationDisplay) {
        mapViewBinding.attachLocationDisplay(display)
    }

    /**
     * 亮屏/回到前台后把蓝点重新拉起来。
     *
     * 熄屏时地图渲染暂停，蓝点会停在离开时的位置（轨迹是另一条路径，照常画到最新）；
     * 恢复后不补这一下，用户要拖一下地图或走几步才看到蓝点跟上来。
     */
    fun refreshLocationDisplay(recording: Boolean) {
        mapViewBinding.refreshLocationDisplay(recording)
    }

    /** 跟随开关；Esri 的自动平移由 `LocationDisplay.autoPanMode` 负责。 */
    fun setFollowEnabled(enabled: Boolean) {
        mapViewBinding.setFollowEnabled(enabled)
    }

    /**
     * 取本次视图用的一套叠加层（轨迹 + 标志 + 量算），交给 Compose 的
     * `MapView(graphicsOverlays = …)`。
     *
     * 每取一次就是一套新的，所以只能在新 `MapView` 组合之前取一次（`MapScreen` 组合开头）。
     */
    fun takeOverlays() = mapViewBinding.takeOverlays()

    /**
     * “定位”按钮（单击）：把地图挪到当前蓝点，并进入跟随。
     *
     * 与原版一致（`MapPage.xaml.cs` 里单击设 `AutoPanMode = Recenter`）：单击的语义是
     * “带我去我现在的位置并跟着我”。蓝点还没出来时挪不动，必须说一句——否则用户点了
     * 没有任何反应，只会以为按钮坏了（计划 E13 的“等待定位…”）。
     */
    fun locate() {
        viewModelScope.launch {
            val centered = mapViewBinding.centerOnLocation()
            if (centered) {
                mapRepository.setFollowMode(FollowMode.RECENTER)
            } else {
                _state.update { it.copy(message = UiText.Res(R.string.track_state_waiting)) }
            }
        }
    }

    /** 长按“定位”后选择的模式（定位 / 导航 / 指南针）。 */
    fun setFollowMode(mode: FollowMode) {
        mapRepository.setFollowMode(mode)
    }

    /** 当前量算状态；null = 没在测量。 */
    val measure get() = mapViewBinding.measure

    fun startMeasure(mode: MeasureMode) {
        mapViewBinding.startMeasure(mode)
    }

    fun stopMeasure() {
        mapViewBinding.stopMeasure()
    }

    /** 测量模式下点地图：加一个量算点。 */
    fun addMeasurePoint(xDp: Float, yDp: Float) {
        mapViewBinding.addMeasurePoint(xDp, yDp)
    }

    /**
     * 点选轨迹线。命中返回最近顶点，未命中返回 null（调用方据此关气泡或继续做要素识别）。
     *
     * 吞掉异常（计划 E5）：`identifyTrack` 在几何投影失败、地图还没就绪时会抛，
     * 它只是一个“锦上添花”的查询，不该让整次点击变成一次错误提示。
     */
    suspend fun identifyTrack(xDp: Float, yDp: Float): TrackHit? = try {
        mapRepository.identifyTrack(xDp, yDp)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        Timber.w(e, "轨迹点选失败")
        null
    }

    /** 启动：读设置 → 读工程 → 建图层 → 恢复视点 → 起底图。 */
    private fun bootstrap() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            settingsRepository.load()
            val settings = settingsRepository.settings.value
            _state.update { it.copy(settings = settings) }
            mapRepository.setMaxScale(settings.maxScale)
            editRepository.setSnappingEnabled(settings.snappingEnabled)

            when (val result = loadProject.run()) {
                is ProjectLoadResult.Loaded -> applyProject(result.state)
                ProjectLoadResult.Empty -> _state.update { it.copy(loading = false) }

                is ProjectLoadResult.Failed -> _state.update {
                    it.copy(loading = false, error = result.error.userMessage())
                }
            }
            // 底图可能整块起不来（地址失效、网络不可用），把原因交给界面提示一次
            basemapRepository.applyCurrent()?.let { error ->
                _state.update { it.copy(message = UiText.Literal(error.userMessage())) }
            }
            settingsRepository.settings.collect { latest ->
                // 最大比例尺改了要立刻生效（Esri 200.8.3 没有 map 级 maxScale，只能自己夹）
                mapRepository.setMaxScale(latest.maxScale)
                // 吸附开关同理：下一次起会话读的就是它
                editRepository.setSnappingEnabled(latest.snappingEnabled)
                _state.update { it.copy(settings = latest) }
            }
        }
        // 编辑状态镜像到界面状态（编辑条据此显示/隐藏）
        viewModelScope.launch {
            editRepository.state.collect { editing ->
                _state.update { it.copy(editing = editing) }
            }
        }
        // 地图被重建（V0 的所有权修复）：底图与图层都属于旧地图，底图要重新挂一层
        viewModelScope.launch {
            var previous: ArcGISMap? = null
            mapViewBinding.map.collect { current ->
                if (previous != null && previous !== current) {
                    Timber.i("地图对象已重建，重挂底图")
                    basemapRepository.applyCurrent()?.let { error ->
                        _state.update { it.copy(message = UiText.Literal(error.userMessage())) }
                    }
                }
                previous = current
            }
        }
    }

    private fun applyProject(loaded: ProjectState) {
        project = loaded
        val entries = loaded.layers
        _state.update {
            it.copy(
                loading = false,
                layers = entries,
                groups = LayerGroups.build(entries, expandedFor(entries)),
                selectedIndex = loaded.selectedIndex,
                unavailableNotice = unavailableNotice(entries),
                // 换包后旧摘要卡指向的图层可能已经不在了，属性表也查不到
                selection = null,
            )
        }
        loaded.viewpoint?.let { extent ->
            if (!ViewpointRules.isProjectable(extent)) {
                // 退化值或坐标系认不出的视点不能恢复：否则地图会停在零经度零纬度
                Timber.w("工程视点不可用（退化或坐标系未知），忽略：%s", extent)
                return@let
            }
            viewModelScope.launch { mapRepository.zoomToViewpoint(extent) }
        }
    }

    /**
     * 视点/比例尺这类“每帧都在变”的值不再逐帧写回 state：
     * 逐帧 `_state.update` 会让整页（含地图容器）每帧重组，实测慢帧比例 24.6%→GisToolbox 的 5.9% 差在这里。
     * 现在聚合成 200ms 一次推给界面；地图侧（[mapViewBinding]）仍逐帧收到最新值，退出保存不受影响。
     */
    private var latestViewport: MapSnapshot? = null
    private var viewportPushJob: Job? = null

    /** 导入进度的节流状态（见 [onImportProgress]）。 */
    private var lastProgressStage: ImportStage? = null
    private var lastProgressAtMillis: Long = 0L

    /** 上一次查询的条件：失败提示上的“重试”拿它重发，不必让用户重填。 */
    private var pendingQuery: Pair<LayerId, FeatureQuery>? = null

    private fun updateViewport(block: (MapSnapshot) -> MapSnapshot) {
        val current = latestViewport ?: _state.value.snapshot
        latestViewport = block(current)
        if (viewportPushJob?.isActive == true) {
            return
        }
        viewportPushJob = viewModelScope.launch {
            delay(VIEWPORT_PUSH_INTERVAL_MS)
            val snapshot = latestViewport ?: return@launch
            _state.update { it.copy(snapshot = snapshot) }
        }
    }

    /** 地图范围变化：缓存下来，退出时保存。 */
    fun onExtentChanged(extent: MapViewExtent?) {
        mapViewBinding.updateViewpoint(extent)
        updateViewport { it.copy(extent = extent) }
    }

    fun onScaleChanged(scale: Double) {
        mapViewBinding.updateScale(scale)
        updateViewport { it.copy(scale = scale) }
    }

    fun onUnitsPerDipChanged(units: Double) {
        updateViewport { it.copy(unitsPerDip = units) }
    }

    fun onRotationChanged(rotation: Double) {
        updateViewport { it.copy(rotation = rotation) }
    }

    fun toggleLayer(id: LayerId, visible: Boolean) {
        val updated = setLayerVisible.run(project, id, visible)
        project = updated
        refreshLayers(updated)
        project.layers.firstOrNull { it.id == id }?.let { entry ->
            persistPatches(listOf(LayersPatch.SetVisible(entry.id.value, visible)))
        }
    }

    fun toggleGroup(name: String) {
        val updated = setGroupVisible.run(project, name)
        project = updated
        refreshLayers(updated)
        // 分组可见性在 layers.json 里是逐图层的 LayerVisible：整组一起写
        val patches = updated.layers
            .filter { inGroup(it, name) }
            .map { LayersPatch.SetVisible(it.id.value, it.visible) }
        persistPatches(patches)
    }

    /**
     * 图层是否属于分组 [name]。
     *
     * 未分组图层的 `group` 是 null，而分组视图里那一组叫 `（无）`；直接比字符串会让
     * “（无）”整组的显隐永远写不回文件（点了有效、重启就回滚）。
     */
    private fun inGroup(entry: LayerEntry, name: String): Boolean =
        if (name == LayerGroups.UNGROUPED) {
            entry.info.group.isNullOrBlank()
        } else {
            entry.info.group == name
        }

    /** 图层配置改动的统一出口：失败只记日志，界面状态已经改了、下次进工程以文件为准。 */
    private fun persistPatches(patches: List<LayersPatch>) {
        if (patches.isEmpty()) {
            return
        }
        viewModelScope.launch {
            runCatching { projectRepository.applyLayerPatches(patches) }
                .onFailure { Timber.w(it, "图层配置写回失败") }
        }
    }

    /**
     * 把第 [from] 个图层移到第 [to] 个位置（长按拖动松手时调一次）。
     *
     * 顺序是图层配置的一部分：既刷新内存里的工程状态与面板，也写回 `layers.json` 的数组顺序，
     * 桌面端打开同一份包看到的次序与手机一致。
     */
    fun moveLayer(from: Int, to: Int) {
        if (from == to || from !in project.layers.indices || to !in project.layers.indices) {
            return
        }
        val reordered = project.layers.toMutableList().apply { add(to, removeAt(from)) }
        project = project.copy(layers = reordered)
        refreshLayers(project)
        viewModelScope.launch {
            mapRepository.applyLayerOrder(reordered.map { it.id })
        }
        persistPatches(listOf(LayersPatch.SetOrder(reordered.map { it.id.value })))
    }


    /**
     * 改图层颜色：先应用到地图（即时可见），再把新颜色写回 `layers.json`。
     *
     * [key] 为空 = 改默认符号；分类着色的单个值传具体 key。
     */
    fun setLayerColor(id: LayerId, argb: Int, key: String? = null) {
        mapRepository.setSymbolColor(id, argb, key)
        // 面板的状态来自 project，必须同步回来：否则抽屉关掉再打开还是旧颜色/旧标注
        syncLayerInfo(id)
        project.layers.firstOrNull { it.id == id }?.let { entry ->
            persistPatches(listOf(LayersPatch.SetSymbolColor(entry.id.value, key, argb)))
        }
    }

    /** 改标注：开关、字段、字号一起应用并写回。 */
    fun setLayerLabels(id: LayerId, enabled: Boolean, field: String?, fontSize: Double?) {
        mapRepository.setLabels(id, enabled, field, fontSize)
        syncLayerInfo(id)
        project.layers.firstOrNull { it.id == id }?.let { entry ->
            persistPatches(listOf(LayersPatch.SetLabels(entry.id.value, enabled, field, fontSize)))
        }
    }

    /**
     * 把当前工程打成`.mbmpkg`，返回给界面用的提示语。
     *
     * 打包是 IO，调用方在协程里跑；这里不弹提示，因为视图才知道该用哪一层的 snackbar。
     */
    suspend fun exportPackage(): PackageExport = when (val result = exportRepository.exportProjectPackage()) {
        is ExportResult.Exported ->
            PackageExport("已导出地图包 " + java.io.File(result.path).name, result.path)

        is ExportResult.Failed -> PackageExport("导出失败：" + result.message, null)
    }

    /** 样式改完后把运行时里的配置副本搬回工程状态，面板与写盘用同一份。 */
    private fun syncLayerInfo(id: LayerId) {
        val info = mapRepository.layerInfo(id) ?: return
        val updated = project.layers.map { entry ->
            if (entry.id == id) entry.copy(info = info) else entry
        }
        project = project.copy(layers = updated)
        refreshLayers(project)
    }

    /** 把图层换到另一个分组；[group] 为空表示移出分组。 */
    fun setLayerGroup(id: LayerId, group: String?) {
        val updated = project.layers.map { entry ->
            if (entry.id == id) entry.copy(info = entry.info.copy(group = group)) else entry
        }
        project = project.copy(layers = updated)
        refreshLayers(project)
        persistPatches(listOf(LayersPatch.SetGroup(id.value, group)))
    }

    fun toggleGroupExpanded(name: String) {
        // 从“全部展开”的默认态收起一组时，必须先把兜底集合落成真实值：
        // 否则只存下这一组，其余组会因为集合里没有它们而被当成收起
        val effective = expandedFor(project.layers)
        val next = if (name in effective) effective - name else effective + name
        saveUiPreference { it.copy(expandedGroups = next) }
        _state.update { it.copy(groups = LayerGroups.build(project.layers, next)) }
    }

    /** 展开集合：设置里有就用设置，从没存过（空）按“全部展开”算。 */
    private fun expandedFor(layers: List<LayerEntry>): Set<String> =
        _state.value.settings.expandedGroups.ifEmpty { LayerGroups.allExpanded(layers) }

    fun setGrouped(grouped: Boolean) {
        _state.update { it.copy(grouped = grouped) }
        saveUiPreference { it.copy(layersGrouped = grouped) }
    }

    /**
     * 界面习惯的落盘（展开状态、分组/平铺）。
     *
     * 与图层配置分开：这些是纯界面状态，`layers.json` 里没有对应字段，塞进去等于给桌面端
     * 添一个它不认识的键（A6 计划 Q18）。
     */
    private fun saveUiPreference(transform: (MapSettings) -> MapSettings) {
        viewModelScope.launch {
            runCatching { settingsRepository.update(transform) }
                .onFailure { Timber.w(it, "界面偏好保存失败") }
        }
    }

    fun zoomToAll() {
        viewModelScope.launch {
            if (!zoomToLayers.run(null)) {
                _state.update { it.copy(message = UiText.Res(R.string.map_no_zoomable_layer)) }
            }
        }
    }

    /** [factor] > 1 放大；单击按钮传 3，长按传 10。 */
    fun zoomBy(factor: Double) {
        viewModelScope.launch { mapRepository.zoomBy(factor) }
    }

    fun zoomToLayer(id: LayerId) {
        viewModelScope.launch {
            if (!zoomToLayers.run(id)) {
                _state.update { it.copy(message = UiText.Res(R.string.map_layer_no_extent)) }
            }
        }
    }

    /** 点击地图：识别要素 → 选中 → 缩放到要素 → 底部摘要。 */
    fun onTap(x: Float, y: Float) {
        viewModelScope.launch {
            val hit = mapRepository.identify(x, y)
            if (hit == null) {
                mapRepository.clearSelection()
                _state.update { it.copy(selection = null) }
                return@launch
            }
            val extent = featureRepository.featureExtent(hit.layerId, hit.objectId)
            if (extent != null) {
                mapRepository.zoomToViewpoint(extent)
            }
            ensureLayerVisible(hit.layerId)
            _state.update {
                it.copy(
                    selection = SelectionUi(
                        title = hit.title,
                        details = hit.details,
                        layerId = hit.layerId.value,
                        objectId = hit.objectId,
                    ),
                )
            }
        }
    }

    /**
     * 把“恰好被隐藏”的图层打开。
     *
     * 定位与查询都是“用户的注意力已经落到这一层上了”，而隐藏图层上的高亮谁也看不见：
     * 视野飞过去、摘要卡弹出来、图上却什么都没有。与手动点选同一处理（并写回 layers.json）。
     */
    private fun ensureLayerVisible(layerId: LayerId) {
        val entry = project.layers.firstOrNull { it.id == layerId } ?: return
        if (entry.visible) {
            return
        }
        val updated = setLayerVisible.run(project, layerId, true)
        project = updated
        refreshLayers(updated)
        persistPatches(listOf(LayersPatch.SetVisible(layerId.value, true)))
    }

    fun clearSelection() {
        mapRepository.clearSelection()
        _state.update { it.copy(selection = null) }
    }

    /**
     * 选中并缩放到某个要素（属性表/查询结果的「定位」用）。
     *
     * 走的是与手动点选完全相同的落地状态：图上高亮 + 顶部摘要卡。早先这里只选中不建卡片，
     * 于是“定位之后按返回”没有任何东西可取消，返回直接落到双击退出上（用户 2026-12-06 反馈）。
     */
    fun locateFeature(layerId: String, objectId: Long) {
        viewModelScope.launch {
            val id = LayerId(layerId)
            val hit = mapRepository.locateFeature(id, objectId)
            if (hit == null) {
                _state.update { it.copy(message = UiText.Res(R.string.map_feature_not_found)) }
                return@launch
            }
            featureRepository.featureExtent(id, objectId)?.let { mapRepository.zoomToViewpoint(it) }
            ensureLayerVisible(id)
            _state.update {
                it.copy(
                    selection = SelectionUi(
                        title = hit.title,
                        details = hit.details,
                        layerId = hit.layerId.value,
                        objectId = hit.objectId,
                    ),
                )
            }
        }
    }

    /**
     * 打开某个图层的「查询要素」条件抽屉。
     *
     * 字段要先把表读一页才知道（`layers.json` 里的字段配置可能缺项），所以抽屉先以
     * 空字段打开、读到再填；读失败就整条提示掉，不要留一个空白的条件列表。
     */
    fun startQuery(entry: LayerEntry) {
        _state.update { it.copy(query = QueryUi(entry.id.value, entry.displayName, loading = true)) }
        viewModelScope.launch {
            when (val result = featureRepository.loadPage(entry.id, 0, 1, null)) {
                is AttributePageResult.Loaded -> _state.update { current ->
                    current.copy(query = current.query?.copy(fields = result.page.fields, loading = false))
                }

                is AttributePageResult.Failed -> _state.update {
                    it.copy(query = null, message = UiText.Literal(result.error.userMessage()))
                }
            }
        }
    }

    fun closeQuery() {
        _state.update { it.copy(query = null) }
    }

    /**
     * 执行查询：命中要素**全部选中**并缩放到结果范围，结果清单交给属性表抽屉。
     *
     * 与桌面 `QueryFeaturesViewModel.QueryAsync` 同一口径（查 → 全选 → 缩放到合并范围），
     * 只是“结果列表”复用了属性表——手机屏幕放不下“对话框 + 地图 + 列表”三件套。
     */
    fun selectQueryResults(layerId: String, query: FeatureQuery) {
        _state.update { it.copy(query = null) }
        pendingQuery = LayerId(layerId) to query
        runQuery(LayerId(layerId), query)
    }

    /** 查询失败后重试上一次的条件（提示里的“重试”按钮）。 */
    fun retryQuery() {
        val pending = pendingQuery ?: return
        runQuery(pending.first, pending.second)
    }

    fun dismissQueryFailure() {
        _state.update { it.copy(queryFailed = false) }
    }

    private fun runQuery(layerId: LayerId, query: FeatureQuery) {
        viewModelScope.launch {
            val clause = when (val built = QueryWhereBuilder.build(query)) {
                is QueryWhereBuilder.Result.Invalid -> {
                    _state.update { it.copy(message = UiText.Literal(built.reason)) }
                    return@launch
                }

                is QueryWhereBuilder.Result.Built -> built.clause
            }
            // 隐藏图层上“全选高亮”等于什么也没发生：先把它打开
            ensureLayerVisible(layerId)
            val count = runCatching { mapRepository.selectFeatures(layerId, clause) }
                .getOrElse { error ->
                    Timber.w(error, "查询要素失败")
                    -1
                }
            // 图上现在亮着的是一批要素，摘要卡却还指着上一次单选的要素：清掉，
            // 否则“卡片说 A、图上一片都亮着”，看不出这批结果是查询来的
            when {
                // 查询本身失败：与“命中 0 条”分开提示，否则库坏了会被当成条件写错
                count < 0 -> _state.update { it.copy(queryFailed = true, selection = null) }

                count == 0 -> _state.update {
                    it.copy(message = UiText.Res(R.string.query_result_empty), selection = null)
                }

                else -> _state.update { it.copy(selection = null) }
            }
        }
    }

    /**
     * 删除图层：先把工程配置写回，再摘图层、删表。
     *
     * 顺序是“工程事实优先”：写盘失败就整体不动（图上与库里都保持原样），
     * 表删不掉则只提示一句——图层已经不在工程里了，不该为此把它再挂回去。
     */
    fun removeLayer(entry: LayerEntry) {
        viewModelScope.launch {
            val written = runCatching {
                projectRepository.applyLayerPatches(listOf(LayersPatch.RemoveLayer(entry.id.value)))
            }.onFailure { Timber.w(it, "删除图层：写回 layers.json 失败") }.getOrDefault(false)
            if (!written) {
                _state.update { it.copy(message = UiText.Res(R.string.layers_delete_failed)) }
                return@launch
            }
            val tableDeleted = runCatching { mapRepository.removeLayer(entry.id) }
                .onFailure { Timber.w(it, "删除图层：删表失败") }
                .getOrDefault(false)
            project = project.copy(layers = project.layers.filterNot { it.id == entry.id })
            refreshLayers(project)
            _state.update {
                it.copy(
                    // 摘要卡指着被删的图层时，卡片必须一起消失
                    selection = if (it.selection?.layerId == entry.id.value) null else it.selection,
                    message = if (tableDeleted) {
                        UiText.Res(R.string.layers_delete_done, listOf(entry.displayName))
                    } else {
                        UiText.Res(R.string.layers_delete_table_failed)
                    },
                )
            }
        }
    }

    /** 导入：系统文件选择器选完、或收件箱里点了导入之后调用。 */
    fun importPackage(source: ImportSource) {
        if (_state.value.import.running) {
            return
        }
        viewModelScope.launch {
            // 失败时把内存里的工程放回原样：图层面板不能因为一次失败就变成“没有图层”
            val previous = project
            lastProgressStage = null
            lastProgressAtMillis = 0L
            _state.update {
                it.copy(import = ImportUi(running = true, stage = ImportStage.COPYING))
            }
            when (val result = importUseCase.run(source) { onImportProgress(it) }) {
                is ImportResult.Success -> {
                    // 换包后旧历史里的 OID 已经指向另一份数据，撤销会删错要素
                    editRepository.clearHistory()
                    applyProject(result.state)
                    basemapRepository.applyCurrent()?.let { error ->
                        _state.update { it.copy(message = UiText.Literal(error.userMessage())) }
                    }
                    _state.update {
                        it.copy(
                            import = ImportUi(),
                            message = UiText.Res(
                                R.string.map_import_success,
                                listOf(
                                    result.state.packageName.orEmpty(),
                                    result.state.layers.size,
                                ),
                            ),
                        )
                    }
                }

                is ImportResult.Failed -> {
                    project = previous
                    _state.update { it.copy(import = ImportUi(error = result.error.userMessage())) }
                }
            }
        }
    }

    fun dismissImport() {
        _state.update { it.copy(import = ImportUi()) }
    }

    /** 从收件箱导入（文件通道面板用）。 */
    fun importFromInbox(fileName: String) {
        importPackage(ImportSource.Inbox(fileName))
    }

    /**
     * 导入进度是高频回调（103 MB 的包会来几千次），逐次写 StateFlow 会让进度条自己卡，
     * 所以同一阶段内按 [IMPORT_PROGRESS_INTERVAL_MS] 合并；换阶段立刻推。
     */
    private fun onImportProgress(progress: ImportProgress) {
        val now = System.currentTimeMillis()
        val stageChanged = progress.stage != lastProgressStage
        if (!stageChanged && now - lastProgressAtMillis < IMPORT_PROGRESS_INTERVAL_MS) {
            return
        }
        lastProgressStage = progress.stage
        lastProgressAtMillis = now
        _state.update {
            it.copy(
                import = it.import.copy(
                    stage = progress.stage,
                    doneBytes = progress.doneBytes,
                    totalBytes = progress.totalBytes,
                ),
            )
        }
    }

    fun dismissMessage() {
        _state.update { it.copy(message = null) }
    }

    fun dismissError() {
        _state.update { it.copy(error = null) }
    }

    fun dismissUnavailableNotice() {
        _state.update { it.copy(unavailableNotice = null) }
    }

    /** 进后台时保存视点与当前选中（都写回 layers.json，它是图层配置的唯一来源）。 */
    fun saveState() {
        viewModelScope.launch {
            runCatching {
                // 视点与选中项是两件事：视点不可用时只跳过视点，不能连“上次选中哪一层”
                // 一起丢掉（全仓只有这一处写 SetSelectedIndex）
                val patches = buildList {
                    mapRepository.currentViewpoint()
                        ?.takeIf { ViewpointRules.isProjectable(it) }
                        ?.let { add(LayersPatch.SetViewpoint(it)) }
                    add(LayersPatch.SetSelectedIndex(_state.value.selectedIndex))
                }
                projectRepository.applyLayerPatches(patches)
            }.onFailure { Timber.w(it, "保存视点失败") }
        }
    }

    // ---- 编辑（A5） ----

    /**
     * 组合开始前先确认地图对象归属于当前 Activity。
     *
     * 必须在 `MapView` 组合之前调用：`geoview-compose` 在组合阶段就 `setMap`，
     * 等到 `attachProxy` 再换图已经来不及（会在组合阶段抛所有权异常）。
     *
     * 界面的用法是**只在组合开头取一次返回值**，不要订阅地图流——旧窗口的订阅会拿到
     * 新地图并对着自己的 `MapView` 再 `setMap` 一次，正是所有权异常的来源。
     */
    fun prepareMapForActivity(token: Int): ArcGISMap = mapViewBinding.prepareMapForActivity(token)


    fun attachGeometryEditor(editor: GeometryEditor?) {
        mapViewBinding.attachGeometryEditor(editor)
    }

    /** 断开编辑器；只在这个编辑器仍属于当前视图时才断。 */
    fun detachGeometryEditor(editor: GeometryEditor) {
        mapViewBinding.detachGeometryEditor(editor)
    }

    /**
     * 视图销毁：告诉数据层“这个视图没了”，下一个视图才能安全复用同一张地图。
     *
     * [epoch] 是 [attachProxy] 当时给的回执——旧窗口的视图可能在新视图挂好之后才销毁，
     * 凭编号认领才不会把新视图的代理和定位一起拆掉。
     */
    fun onViewDetached(epoch: Int) {
        mapViewBinding.detachView(epoch)
    }

    /** 可绘制的图层：可见 + 允许编辑 + 表可写。 */
    fun drawableLayers(): List<LayerEntry> = editableLayersUseCase.run(project)

    fun startDraw(layerId: LayerId) {
        viewModelScope.launch {
            when (val result = startDrawUseCase.run(project, layerId)) {
                EditResult.Success -> _state.update { it.copy(selection = null) }
                is EditResult.Failed -> showMessage(UiText.Literal(result.error.userMessage()))
            }
        }
    }

    fun startEditGeometry(layerId: String, objectId: Long) {
        viewModelScope.launch {
            when (val result = startEditGeometryUseCase.run(project, LayerId(layerId), objectId)) {
                EditResult.Success -> _state.update { it.copy(selection = null) }
                is EditResult.Failed -> showMessage(UiText.Literal(result.error.userMessage()))
            }
        }
    }

    fun saveEdit() {
        viewModelScope.launch {
            when (val result = saveEditUseCase.run()) {
                EditResult.Success -> postUndoHint(R.string.edit_message_saved, UndoAction.UNDO)
                is EditResult.Failed -> showMessage(UiText.Literal(result.error.userMessage()))
            }
        }
    }

    /** 取消编辑。是否有改动由界面判断（有改动先弹确认）。 */
    fun cancelEdit() {
        cancelEditUseCase.run()
    }

    fun undoDraft() = editRepository.undoDraft()

    fun redoDraft() = editRepository.redoDraft()

    fun deleteSelectedElement() = editRepository.deleteSelectedElement()

    fun addPart() {
        if (!editRepository.addPart()) {
            showMessage(UiText.Res(R.string.edit_message_add_part_failed))
        }
    }

    /** 删除当前选中的要素：不弹确认，靠随后的 Snackbar 撤销（裁决 Q4=C）。 */
    fun deleteSelectedFeature() {
        val selection = _state.value.selection ?: return
        viewModelScope.launch {
            when (val result = deleteFeatureUseCase.run(project, LayerId(selection.layerId), selection.objectId)) {
                EditResult.Success -> {
                    _state.update { it.copy(selection = null) }
                    postUndoHint(R.string.edit_message_deleted, UndoAction.UNDO)
                }

                is EditResult.Failed -> showMessage(UiText.Literal(result.error.userMessage()))
            }
        }
    }

    /** 撤销最近一次已落库操作；没有可撤销的直接忽略。 */
    fun undo() {
        if (!editRepository.history.value.canUndo) {
            return
        }
        viewModelScope.launch {
            when (val result = undoEditUseCase.run()) {
                EditResult.Success -> postUndoHint(R.string.edit_message_undone, UndoAction.REDO)
                is EditResult.Failed -> showMessage(UiText.Literal(result.error.userMessage()))
            }
        }
    }

    fun redo() {
        if (!editRepository.history.value.canRedo) {
            return
        }
        viewModelScope.launch {
            when (val result = redoEditUseCase.run()) {
                EditResult.Success -> postUndoHint(R.string.edit_message_redone, UndoAction.UNDO)
                is EditResult.Failed -> showMessage(UiText.Literal(result.error.userMessage()))
            }
        }
    }

    /** 选中卡片“属性”：直接编辑表内要素（不必先进几何编辑，裁决 Q5=A）。 */
    fun openSelectedAttributes() {
        val selection = _state.value.selection ?: return
        openAttributes(AttributeTarget.Feature(LayerId(selection.layerId), selection.objectId))
    }

    /** 编辑条“属性”：编辑当前会话里的要素（新建时是草稿要素）。 */
    fun openSessionAttributes() {
        if (!_state.value.editing.active) {
            return
        }
        openAttributes(AttributeTarget.CurrentSession)
    }

    fun updateAttribute(index: Int, text: String) {
        val editor = _state.value.attributeEditor ?: return
        if (index !in editor.drafts.indices) {
            return
        }
        val drafts = editor.drafts.toMutableList()
        drafts[index] = drafts[index].withText(text)
        _state.update { it.copy(attributeEditor = editor.copy(drafts = drafts)) }
    }

    fun dismissAttributeEditor() {
        _state.update { it.copy(attributeEditor = null) }
    }

    /** 抽屉里的提示已经显示过：清掉，避免下次打开又弹一遍。 */
    fun dismissAttributeMessage() {
        _state.update {
            it.copy(attributeEditor = it.attributeEditor?.copy(message = null))
        }
    }

    fun saveAttributes() {
        val editor = _state.value.attributeEditor ?: return
        if (editor.saving) {
            return
        }
        _state.update { it.copy(attributeEditor = editor.copy(saving = true)) }
        viewModelScope.launch {
            when (val result = saveAttributesUseCase.run(editor.target, editor.drafts)) {
                EditResult.Success -> {
                    _state.update { it.copy(attributeEditor = null) }
                    if (editor.target is AttributeTarget.Feature) {
                        // 摘要卡里的字段是点选那一刻的快照，改完不刷新会显示旧值；
                        // 收起卡片（并清掉图上高亮）比让用户怀疑“没保存”更直接
                        mapRepository.clearSelection()
                        _state.update { it.copy(selection = null) }
                        postUndoHint(R.string.edit_message_saved, UndoAction.UNDO)
                    }
                }

                is EditResult.Failed -> {
                    // 提示必须留在抽屉里：抽屉是独立 Dialog 窗口，主界面 Snackbar 会被它盖住
                    _state.update {
                        it.copy(
                            attributeEditor = _state.value.attributeEditor?.copy(
                                saving = false,
                                message = UiText.Literal(result.error.userMessage()),
                                messageToken = System.nanoTime(),
                            ),
                        )
                    }
                }
            }
        }
    }


    private fun openAttributes(target: AttributeTarget) {
        viewModelScope.launch {
            when (val result = loadAttributesUseCase.run(target)) {
                is AttributeLoadResult.Loaded -> {
                    val title = when (target) {
                        AttributeTarget.CurrentSession -> _state.value.editing.layerName.orEmpty()
                        is AttributeTarget.Feature -> project.layers
                            .firstOrNull { it.id == target.layerId }
                            ?.displayName
                            .orEmpty()
                    }
                    _state.update {
                        it.copy(
                            attributeEditor = AttributeEditorUi(
                                target = target,
                                drafts = result.drafts,
                                title = title,
                            ),
                        )
                    }
                }

                is AttributeLoadResult.Failed -> showMessage(UiText.Literal(result.error.userMessage()))
            }
        }
    }

    private fun postUndoHint(messageRes: Int, action: UndoAction) {
        _state.update {
            it.copy(undoHint = UndoHint(UiText.Res(messageRes), action, System.nanoTime()))
        }
    }

    private fun showMessage(text: UiText) {
        _state.update { it.copy(message = text) }
    }

    private fun refreshLayers(updated: ProjectState) {
        _state.update {
            it.copy(
                layers = updated.layers,
                groups = LayerGroups.build(updated.layers, expandedFor(updated.layers)),
            )
        }
    }

    private fun unavailableNotice(entries: List<LayerEntry>): UiText? {
        val unavailable = entries.filter {
            it.availability != com.fshake.mapboard.domain.model.LayerAvailability.Available
        }
        if (unavailable.isEmpty()) {
            return null
        }
        val names = unavailable.take(3).joinToString("、") { it.displayName } +
            if (unavailable.size > 3) "…" else ""
        return UiText.Res(R.string.map_layers_unavailable, listOf(unavailable.size, names))
    }

    override fun onCleared() {
        super.onCleared()
        runCatching { mapRepository.clearSelection() }
    }
}

/** 视点/比例尺写回界面的最小间隔（毫秒）。 */
private const val VIEWPORT_PUSH_INTERVAL_MS = 200L

/** 导入进度写回界面的最小间隔（毫秒）；换阶段时不受它限制。 */
private const val IMPORT_PROGRESS_INTERVAL_MS = 100L









