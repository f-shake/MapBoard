package com.fshake.mapboard.domain.repo

import com.fshake.mapboard.domain.error.ProjectError
import com.fshake.mapboard.domain.model.GeoPoint
import com.fshake.mapboard.domain.model.ImportProgress
import com.fshake.mapboard.domain.model.ImportSource
import com.fshake.mapboard.domain.model.LayerEntry
import com.fshake.mapboard.domain.model.LayerId
import com.fshake.mapboard.domain.model.MapSettings
import com.fshake.mapboard.domain.model.ProjectState
import com.fshake.mapboard.domain.prefs.LayerPrefs
import com.fshake.mapboard.domain.model.AttributePage
import com.fshake.mapboard.domain.model.BasemapRef
import com.fshake.mapboard.domain.model.BasemapSource
import com.fshake.mapboard.contract.layers.MapViewExtent
import kotlinx.coroutines.flow.StateFlow

/** 工程读取的结果。 */
sealed interface ProjectLoadResult {
    data class Loaded(val state: ProjectState) : ProjectLoadResult

    /** 还没有导入过工程。 */
    data object Empty : ProjectLoadResult

    data class Failed(val error: ProjectError) : ProjectLoadResult
}

/** 导入结果。 */
sealed interface ImportResult {
    data class Success(val state: ProjectState) : ImportResult

    data class Failed(val error: ProjectError) : ImportResult
}

/** 属性表一页的读取结果。 */
sealed interface AttributePageResult {
    data class Loaded(val page: AttributePage) : AttributePageResult

    data class Failed(val error: ProjectError) : AttributePageResult
}

/** 底图缓存的统计。 */
data class TileCacheStats(val fileCount: Long, val totalBytes: Long)

/** 点选命中的要素摘要（已按显示名与格式化规则整理好）。 */
data class IdentifyHit(
    val layerId: LayerId,
    val objectId: Long,
    val title: String,
    val details: List<Pair<String, String>>,
)

/**
 * 工程仓储：文件系统那一侧。
 *
 * 只负责“把工程读出来/写进去”，不碰 Esri、不碰 Compose。
 */
interface ProjectRepository {
    /** 读工程并合并本机偏好；缺 `SourceName` 的坏图层在这里被跳过。 */
    suspend fun loadProject(): ProjectLoadResult

    /**
     * 导入 `.mbmpkg`。
     *
     * [source] 区分“系统文件选择器给的 uri”与“收件箱里的文件”，两者走同一条管线；
     * [onProgress] 在 IO 线程上被反复调用（解包按字节上报），实现方负责节流后交给界面。
     */
    suspend fun importPackage(
        source: ImportSource,
        onProgress: (ImportProgress) -> Unit = {},
    ): ImportResult

    suspend fun loadPrefs(): LayerPrefs

    suspend fun savePrefs(prefs: LayerPrefs)
}

/**
 * 地图仓储：Esri 那一侧。
 *
 * 只暴露领域模型，Esri 句柄留在实现里；`attachView` 之类的绑定方法在 `:data` 的具体类上。
 */
interface MapRepository {
    /** 按工程状态建表、套样式、挂到地图上；返回带可用性标记的图层列表。 */
    suspend fun loadLayers(state: ProjectState): List<LayerEntry>

    fun setLayerVisible(id: LayerId, visible: Boolean)

    suspend fun zoomToLayer(id: LayerId): Boolean

    suspend fun zoomToVisibleLayers(): Boolean

    suspend fun zoomToViewpoint(extent: MapViewExtent): Boolean

    /** 以当前比例尺放大/缩小：[factor] > 1 放大，< 1 缩小。 */
    suspend fun zoomBy(factor: Double): Boolean

    /**
     * 设缩放上限（`MapSettings.maxScale`，值越大表示能放得越大）。
     *
     * Esri 200.8.3 没有可写的 `maxScale`（`GeoModel` 里根本没有这个属性），
     * 所以限制由实现方在算目标比例尺时夹取。
     */
    fun setMaxScale(value: Double)

    /** 点选：容差按 dp 给，实现负责换算。 */
    suspend fun identify(xDp: Float, yDp: Float): IdentifyHit?

    suspend fun selectFeature(layerId: LayerId, objectId: Long): Boolean

    fun clearSelection()

    suspend fun currentViewpoint(): MapViewExtent?

    /**
     * 用一条轨迹重建叠加层；[levels] 与 [points] 等长，是每个点的速度色级。
     *
     * 色级而不是“速度值”：Esri 的线符号是单色的，颜色只能按色级分组成若干条折线，
     * 所以分组这件事在领域层就算好，`:data` 只负责按键放点。
     *
     * [segmentStarts] 是“这个点开启了新分段”（定位来源刚切换）的标记，与 [points] 等长。
     * 那里**不能连线**：两个来源的坐标可能差着几公里，连起来就是一条横跨半个中国的假线。
     * 缺省为空表示整条轨迹一段到底。
     */
    suspend fun showTrack(
        points: List<GeoPoint>,
        levels: List<Int>,
        segmentStarts: List<Boolean> = emptyList(),
    ): Boolean

    /**
     * 记录中追加一个点（[level] 是它的色级），叠加层随之延长。
     *
     * [newSegment] 为真时这个点与上一个点之间不连线——理由同 [showTrack]。
     */
    suspend fun appendTrackPoint(point: GeoPoint, level: Int, newSegment: Boolean = false)

    /** 清掉轨迹叠加；不碰要素图层与底图。
     *
     * 挂起函数是有意的：叠加层是 Esri 的 `GraphicsOverlay`，只能在主线程动。调用方（界面
     * 状态机的协程）经常刚从 IO 线程回来——`clearTrack` 若按同步放行，就会在后台线程清图形。
     */
    suspend fun clearTrack()

    /**
     * 当前的“跟随蓝点”是否真的开着。
     *
     * 界面上的开关不能只往下发：用户在地图上拖一把，Esri 会把 `autoPanMode` 自己退回 `Off`，
     * 不读回来的话开关会一直显示“跟随中”，而地图早就不跟了。这个流是 SDK 的真实状态的镜像。
     */
    val followEnabled: StateFlow<Boolean>

    fun clear()
}

/** 要素仓储：只读查询与分页。 */
interface FeatureRepository {
    suspend fun loadPage(layerId: LayerId, pageIndex: Int, pageSize: Int): AttributePageResult

    suspend fun featureExtent(layerId: LayerId, objectId: Long): MapViewExtent?
}

/** 瓦片缓存仓储。 */
interface TileRepository {
    suspend fun stats(): TileCacheStats

    suspend fun clear(): TileCacheStats
}

/** 设置仓储：内存里一份 `StateFlow`，落盘用 JSON。 */
interface SettingsRepository {
    val settings: StateFlow<MapSettings>

    suspend fun load()

    suspend fun update(transform: (MapSettings) -> MapSettings)
}

/** 底图仓储：内置 + 自定义源的目录、切换、删除与缓存清理。 */
interface BasemapRepository {
    fun catalog(settings: MapSettings): List<BasemapSource>

    /** 解析当前选中项；找不到时回落到内置源（返回的 source 一定存在）。 */
    fun resolve(settings: MapSettings): BasemapSource

    /** 校验自定义源；返回 null 表示合法。[ProjectError.CustomBasemapInvalid] 带文案。 */
    fun validate(name: String, urlTemplate: String): ProjectError?

    fun nextCustomId(settings: MapSettings): String

    /**
     * 换底图。返回 null 表示成功；否则是给用户看的失败原因
     * （换源后新建的底图图层起不来，最常见的是地址不通）。
     */
    suspend fun switchTo(ref: BasemapRef): ProjectError?

    /**
     * 按当前设置重建底图图层（启动与换源后用）。
     *
     * 返回 null 表示成功；否则是给用户看的失败原因（F17 的“底图加载失败”提示用它）。
     */
    suspend fun applyCurrent(): ProjectError?

    /** 删除自定义源；返回 null 表示成功，否则是重建底图时失败的原因。 */
    suspend fun removeCustom(id: String): ProjectError?

    suspend fun clearCache(): TileCacheStats
}
