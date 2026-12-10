package com.fshake.mapboard.domain.repo

import com.fshake.mapboard.contract.layers.LayersJsonPatcher
import com.fshake.mapboard.domain.error.ProjectError
import com.fshake.mapboard.domain.model.GeoPoint
import com.fshake.mapboard.domain.model.ImportProgress
import com.fshake.mapboard.domain.model.ImportSource
import com.fshake.mapboard.domain.model.LayerEntry
import com.fshake.mapboard.contract.layers.LayerInfo
import com.fshake.mapboard.domain.model.LayerId
import com.fshake.mapboard.domain.model.MapSettings
import com.fshake.mapboard.domain.model.ProjectState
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
 * 点中轨迹线时命中的一个点。
 *
 * [trackId] 区分是哪一条轨迹：多条轨迹可以同时显示，点哪条就要弹哪条的点。
 * 只回索引与坐标：气泡要显示的统计信息由 `TrackRepository.pointInfo` 现查，
 * 地图侧不该同时承担“查库”的职责。
 */
data class TrackHit(
    val trackId: String,
    val pointIndex: Int,
    val latitude: Double,
    val longitude: Double,
)

/**
 * 定位显示的工作模式。
 *
 * 对应原版长按“定位”弹出的三项：定位（[RECENTER]）、导航（[NAVIGATION]）、
 * 指南针（[COMPASS]），加上关闭（[OFF]）。单击定位按钮 = [RECENTER]，与长按菜单里的
 * “定位”是同一个动作——原版就是这么做的，用户点一次就想要地图跟着走。
 */
enum class FollowMode {
    OFF,
    RECENTER,
    NAVIGATION,
    COMPASS,
}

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

    /**
     * 把图层配置的改动写回 `layers.json`。
     *
     * 返回是否真的写了盘：文件不存在、或内容与原来一致时返回 false（不产生备份、不写盘）。
     * 这条通路是“手机也是图层配置的写者”的入口（用户 2026-12-06 裁决），写回细节见
     * `LayersJsonPatcher`。
     */
    suspend fun applyLayerPatches(patches: List<LayersJsonPatcher.Patch>): Boolean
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

    /**
     * 按给定顺序重排地图上的图层。
     *
     * Esri 按“添加到地图”的顺序绘制，重排必须真的 remove + add；
     * 顺序本身属于图层配置，写回文件由调用方负责（`layers.json` 的数组次序）。
     */
    suspend fun applyLayerOrder(ids: List<LayerId>)

    /**
     * 删除图层：从地图上摘掉，并删掉地数据库里对应的表。
     *
     * 返回 false 有两种情况——图层本来就不在（别处已删），或表删不掉（不存在/被占用）。
     * 后者仍然把图层从地图上摘掉了：调用方据此只提示一句，不把工程留在“看着有、点着没有”的状态。
     */
    suspend fun removeLayer(id: LayerId): Boolean

    /**
     * 改符号颜色：[argb] 是 0xAARRGGBB，[key] 为空改默认符号，否则改该分类值的符号。
     *
     * 只改显示，不改数据；写回 `layers.json` 由调用方负责。
     */
    fun setSymbolColor(id: LayerId, argb: Int, key: String? = null)

    /** 改标注：开关、字段、字号；[field] 为空时保留原字段。 */
    fun setLabels(id: LayerId, enabled: Boolean, field: String?, fontSize: Double?)

    /** 样式改完后取回生效的配置副本，界面据此刷新面板（否则抽屉里还是旧值）。 */
    fun layerInfo(id: LayerId): LayerInfo?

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

    /**
     * 点选轨迹线：命中时返回离点击位置最近的**顶点**。
     *
     * 为什么要找顶点而不是直接用点击坐标：气泡显示的是“这一个点”的时间/速度/海拔，
     * 点在线段中间时没有“这一个点”，只能就近取一个。容差与要素识别一致（10dp）。
     * 轨迹没有叠加时返回 null。
     */
    suspend fun identifyTrack(xDp: Float, yDp: Float): TrackHit?

    /**
     * 选中一个要素并返回它的摘要；要素不存在时返回 null。
     *
     * 属性表/查询结果里的「定位」用它：选中与摘要必须是同一个要素，分两次查会出现
     * “卡片显示 A、图上亮着 B”的窗口期。
     */
    suspend fun locateFeature(layerId: LayerId, objectId: Long): IdentifyHit?

    /**
     * 按条件把该图层的要素**全部**选中，并缩放到结果范围；返回命中数（0 = 没命中）。
     *
     * 查询要素用。桌面端就是“查 → `SelectFeaturesAsync` 全选 → 缩放到合并范围”
     * （`QueryFeaturesViewModel.QueryAsync`），这里保持同一语义：选中态交给 SDK 渲染，
     * 不自己画覆盖层——覆盖层会和要素的压盖关系脱节，选中色也会与桌面不一致。
     */
    suspend fun selectFeatures(layerId: LayerId, where: String?): Int

    fun clearSelection()

    suspend fun currentViewpoint(): MapViewExtent?

    /**
     * 用一条轨迹重建叠加层；[levels] 与 [points] 等长，是每个点的速度色级。
     *
     * [trackId] 标识这条轨迹（用会话 id 的字符串）：多条轨迹可以同时显示，每条一个
     * 独立的叠加层，重复调用同一个 id 是“替换这一条”，不动别的。
     *
     * 色级而不是“速度值”：Esri 的线符号是单色的，颜色只能按色级分组成若干条折线，
     * 所以分组这件事在领域层就算好，`:data` 只负责按键放点。
     *
     * [segmentStarts] 是“这个点开启了新分段”（定位来源刚切换）的标记，与 [points] 等长。
     * 那里**不能连线**：两个来源的坐标可能差着几公里，连起来就是一条横跨半个中国的假线。
     * 缺省为空表示整条轨迹一段到底。
     *
     * [fit] 决定画完要不要把视点缩放到这条轨迹：列表里的显示开关只管“画不画”，
     * 是否移动视点由调用方判断（见 `TrackViewport`）；默认 true 保持“打开就看它”的老语义。
     */
    suspend fun showTrack(
        trackId: String,
        points: List<GeoPoint>,
        levels: List<Int>,
        segmentStarts: List<Boolean> = emptyList(),
        fit: Boolean = true,
    ): Boolean

    /**
     * 记录中追加一个点（[level] 是它的色级），叠加层随之延长。
     *
     * [newSegment] 为真时这个点与上一个点之间不连线——理由同 [showTrack]。
     */
    suspend fun appendTrackPoint(
        trackId: String,
        point: GeoPoint,
        level: Int,
        newSegment: Boolean = false,
    )

    /** 清掉一条轨迹的叠加；不碰其它轨迹、要素图层与底图。 */
    suspend fun clearTrack(trackId: String)

    /**
     * 在地图上标出被点中的轨迹点（圆环标志）。
     *
     * 气泡自己会跟着地图走，但用户仍然需要“到底指哪一颗点”的视觉锚点；桌面端用的是
     * `GpxMapView.pointGraphic` 那张定位标志图。轨迹没在显示、索引越界时返回 false。
     */
    suspend fun highlightTrackPoint(trackId: String, pointIndex: Int): Boolean

    /** 收掉选中点标志（卡片关闭、点空白、切轨迹时都要调）。 */
    suspend fun clearTrackPointHighlight()

    /**
     * 清掉**全部**轨迹叠加（“关闭全部轨迹”）。
     *
     * 挂起函数是有意的：叠加层是 Esri 的 `GraphicsOverlay`，只能在主线程动。调用方（界面
     * 状态机的协程）经常刚从 IO 线程回来——若按同步放行，就会在后台线程清图形。
     */
    suspend fun clearTracks()

    /**
     * 当前的“跟随蓝点”是否真的开着。
     *
     * 界面上的开关不能只往下发：用户在地图上拖一把，Esri 会把 `autoPanMode` 自己退回 `Off`，
     * 不读回来的话开关会一直显示“跟随中”，而地图早就不跟了。这个流是 SDK 的真实状态的镜像。
     */
    val followEnabled: StateFlow<Boolean>

    /**
     * 切换定位显示模式（对应原版长按“定位”的三项菜单）。
     *
     * 与 `MapRepositoryImpl.setFollowEnabled(Boolean)` 并存：布尔版是抽屉里“跟随”开关的入口，
     * 只能表达开/关；这里要表达开成哪一种。
     */
    fun setFollowMode(mode: FollowMode)

    fun clear()
}

/** 要素仓储：只读查询与分页。 */
interface FeatureRepository {
    /**
     * 读一页属性行。
     *
     * [where] 是已经翻译好的 where 子句（见 `QueryWhereBuilder`），null 表示不筛。
     * 筛选与分页在同一处做：条数要跟着筛选走，否则“共 37 条”与翻页会各说各话。
     */
    suspend fun loadPage(
        layerId: LayerId,
        pageIndex: Int,
        pageSize: Int,
        where: String? = null,
    ): AttributePageResult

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


