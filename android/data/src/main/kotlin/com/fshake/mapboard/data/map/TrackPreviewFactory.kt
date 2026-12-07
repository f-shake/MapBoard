package com.fshake.mapboard.data.map

import com.arcgismaps.Color
import com.arcgismaps.geometry.Envelope
import com.arcgismaps.geometry.Point
import com.arcgismaps.geometry.Polyline
import com.arcgismaps.geometry.PolylineBuilder
import com.arcgismaps.geometry.SpatialReference
import com.arcgismaps.mapping.ArcGISMap
import com.arcgismaps.mapping.symbology.SimpleLineSymbol
import com.arcgismaps.mapping.symbology.SimpleLineSymbolStyle
import com.arcgismaps.mapping.symbology.SimpleMarkerSymbol
import com.arcgismaps.mapping.symbology.SimpleMarkerSymbolStyle
import com.arcgismaps.mapping.view.Graphic
import com.arcgismaps.mapping.view.GraphicsOverlay
import com.arcgismaps.toolkit.geoviewcompose.MapViewProxy
import com.fshake.mapboard.domain.model.GeoPoint
import com.fshake.mapboard.domain.repo.BasemapRepository
import com.fshake.mapboard.domain.repo.SettingsRepository
import com.fshake.mapboard.domain.track.TrackPalette
import com.fshake.mapboard.domain.track.TrackRunPlan
import com.fshake.mapboard.data.basemap.XyzTiledLayerFactory
import javax.inject.Inject
import javax.inject.Singleton
import timber.log.Timber

/**
 * 轨迹详情页那张“预览地图”的工厂。
 *
 * 为什么必须是独立的一套对象：Esri 的对象是**单所有者**，同一个 `ArcGISMap` 或
 * `GraphicsOverlay` 同时挂到两个 `MapView` 上会抛 `ObjectAlreadyOwnedException`
 * （主地图那边为此专门写了换地图的逻辑，见 `MapRuntime.attachProxy`）。所以详情页
 * 自己造一张地图、自己挂一个叠加层，和主地图不共享任何 Esri 实例。
 *
 * 底图却**共用磁盘缓存**：`XyzTiledLayerFactory.create` 每次返回的是新图层对象，但瓦片
 * 读写都走同一个 `FileTileCache`（按 z/x/y 存文件），所以进详情页不会重新下载瓦片，
 * 野外断网时只要那片区域之前看过就仍有底图。
 */
@Singleton
class TrackPreviewFactory @Inject constructor(
    private val tiledLayers: XyzTiledLayerFactory,
    private val basemaps: BasemapRepository,
    private val settings: SettingsRepository,
) {

    /**
     * 造一套只属于某一次 `MapView` 组合的预览对象。
     *
     * 每次组合都要新建：旋转、深浅色切换都会让 Compose 重建 `MapView`，而旧地图还归旧视图所有。
     */
    fun create(): TrackPreviewSession {
        val map = ArcGISMap()
        runCatching {
            val source = basemaps.resolve(settings.settings.value)
            map.operationalLayers.add(tiledLayers.create(source, cacheEnabled = true))
        }.onFailure { Timber.w(it, "预览底图创建失败，预览图将只有轨迹线") }
        return TrackPreviewSession(map)
    }
}

/**
 * 一次预览图的会话：一张地图、一个叠加层、一条轨迹与一颗游标点。
 *
 * 只做“把轨迹画出来”这件事：不读库、不管要素图层、不参与编辑与量算。
 */
class TrackPreviewSession(val map: ArcGISMap) {

    /** 这一套叠加层只归本会话的 `MapView`。 */
    val overlay: GraphicsOverlay = GraphicsOverlay()

    private val lineSymbol = SimpleLineSymbol(
        SimpleLineSymbolStyle.Solid,
        Color(LINE_COLOR),
        LINE_WIDTH,
    )

    private val cursorSymbol = SimpleMarkerSymbol(
        SimpleMarkerSymbolStyle.Circle,
        Color(CURSOR_FILL_COLOR),
        CURSOR_SIZE,
    ).apply {
        outline = SimpleLineSymbol(
            SimpleLineSymbolStyle.Solid,
            Color(CURSOR_OUTLINE_COLOR),
            CURSOR_OUTLINE_WIDTH,
        )
    }

    private var cursorGraphic: Graphic? = null

    /** 整条轨迹的包围盒；没有轨迹时为 null（调用方据此决定不缩放）。 */
    var extent: Envelope? = null
        private set

    /**
     * 把整条轨迹切成按色级上色的折线，**只算几何，不碰 overlay**。
     *
     * 拆出来是为了能在后台线程跑：两万点的 `PolylineBuilder` 加包围盒扫描要几百毫秒，
     * 压在主线程上就是详情页首帧卡住。几何对象本身可以离线程构造（不可变），挂到
     * `GraphicsOverlay` 的活留给 [showTrack]，那一步在 Main 上做。
     *
     * 返回 null 表示点太少，画不出线。
     */
    fun buildTrack(points: List<GeoPoint>, segmentStarts: List<Boolean>, levels: List<Int>): TrackDraw? {
        if (points.size < 2) {
            return null
        }
        var minX = Double.MAX_VALUE
        var minY = Double.MAX_VALUE
        var maxX = -Double.MAX_VALUE
        var maxY = -Double.MAX_VALUE
        var builder = PolylineBuilder(WGS84)
        var currentLevel = levels.firstOrNull() ?: 0
        val parts = ArrayList<Polyline>()
        val partLevels = ArrayList<Int>()
        fun flush() {
            val geometry: Polyline = builder.toGeometry()
            if (!geometry.isEmpty) {
                parts += geometry
                partLevels += currentLevel
            }
            builder = PolylineBuilder(WGS84)
        }
        points.forEachIndexed { index, point ->
            val level = levels.getOrElse(index) { 0 }
            val broken = segmentStarts.getOrElse(index) { false }
            if (index > 0 && broken) {
                // 分段起点：不连线，另起一条
                flush()
                currentLevel = level
            } else if (index > 0 && level != currentLevel) {
                // 只是换色级：新旧两段**共享边界点**，否则每换一次色就少一段，线上全是小缺口
                flush()
                currentLevel = level
                points[index - 1].let { previous -> builder.addPoint(previous.longitude, previous.latitude) }
            }
            builder.addPoint(point.longitude, point.latitude)
            if (point.longitude < minX) minX = point.longitude
            if (point.longitude > maxX) maxX = point.longitude
            if (point.latitude < minY) minY = point.latitude
            if (point.latitude > maxY) maxY = point.latitude
        }
        if (builder.toGeometry().isEmpty.not()) {
            flush()
        }
        // 包围盒只取“点最多的那一段”：跨定位来源的假跳点会把包围盒撑到全球，
        // 预览图就成了一张看不出形状的世界地图（主地图 TrackLayer.fitPoints 也是这么做的）
        val ranges = TrackRunPlan.segments(points.mapIndexed { index, _ -> segmentStarts.getOrElse(index) { false } })
        val mainRange = ranges.maxByOrNull { it.last - it.first }
        if (mainRange != null) {
            minX = Double.MAX_VALUE
            minY = Double.MAX_VALUE
            maxX = -Double.MAX_VALUE
            maxY = -Double.MAX_VALUE
            for (index in mainRange) {
                val point = points[index]
                if (point.longitude < minX) minX = point.longitude
                if (point.longitude > maxX) maxX = point.longitude
                if (point.latitude < minY) minY = point.latitude
                if (point.latitude > maxY) maxY = point.latitude
            }
        }
        val bounds = if (minX <= maxX && minY <= maxY) {
            Envelope(Point(minX, minY, WGS84), Point(maxX, maxY, WGS84))
        } else {
            null
        }
        return TrackDraw(parts, partLevels, bounds)
    }

    /**
     * 把 [buildTrack] 算好的折线挂进 overlay 并记下包围盒（Main 线程调用）。
     *
     * 一条线只能一种颜色，所以按“色级相同且不断段”切成一串 `Graphic`——主地图的
     * `TrackLayer` 也是这么做的，两处的线看起来才是同一条轨迹。
     */
    fun showTrack(draw: TrackDraw) {
        overlay.graphics.clear()
        cursorGraphic = null
        extent = draw.extent
        draw.parts.forEachIndexed { index, polyline ->
            overlay.graphics.add(Graphic(polyline, symbolFor(draw.levels.getOrElse(index) { 0 })))
        }
        Timber.d("预览轨迹已画：%d 段", draw.parts.size)
    }

    /** [buildTrack] 的产物：可上色的折线、它们各自的色级、整条轨迹的包围盒。 */
    class TrackDraw(
        val parts: List<Polyline>,
        val levels: List<Int>,
        val extent: Envelope?,
    )

    private fun symbolFor(level: Int): SimpleLineSymbol {
        val key = level.coerceIn(0, TrackPalette.LEVELS - 1)
        return symbols.getOrPut(key) {
            SimpleLineSymbol(
                SimpleLineSymbolStyle.Solid,
                Color(TrackPalette.colorAt(TrackPalette.fractionForLevel(key, MERGED_LEVELS))),
                LINE_WIDTH,
            )
        }
    }

    private val symbols = HashMap<Int, SimpleLineSymbol>()

    /** 把游标点挪到 [point]；传 null 就收掉那颗点。 */
    fun moveCursor(point: GeoPoint?) {
        if (point == null) {
            cursorGraphic?.let { overlay.graphics.remove(it) }
            cursorGraphic = null
            return
        }
        val geometry = Point(point.longitude, point.latitude, WGS84)
        val current = cursorGraphic
        if (current == null) {
            val graphic = Graphic(geometry, cursorSymbol)
            overlay.graphics.add(graphic)
            cursorGraphic = graphic
        } else {
            current.geometry = geometry
        }
    }

    /** 缩放到整条轨迹；没有轨迹或视图还没挂上时返回 false。 */
    suspend fun zoomToTrack(proxy: MapViewProxy): Boolean {
        val target = extent ?: return false
        return runCatching { proxy.setViewpointGeometry(target, PADDING_DP)?.isSuccess == true }
            .getOrElse { false }
    }

    private companion object {
        val WGS84: SpatialReference = SpatialReference.wgs84()

        /** 墨绿（与主色同一族）：预览图的线要像“我们的轨迹”，不是随便一条蓝线。 */
        const val LINE_COLOR: Int = 0xFF1D8348.toInt()
        const val LINE_WIDTH: Float = 3f

        const val CURSOR_FILL_COLOR: Int = 0xFFFFFFFF.toInt()
        const val CURSOR_OUTLINE_COLOR: Int = 0xFF1D8348.toInt()
        const val CURSOR_SIZE: Float = 12f
        const val CURSOR_OUTLINE_WIDTH: Float = 2f

        /** 缩放到包围盒时四周留白（dp）。 */
        /** 缩放时四周留白：**故意留大**，让轨迹不压在水印那条带上（不是裁图，是把边界算进去）。 */
        const val PADDING_DP: Double = 80.0

        /** 色级归并倍数：预览图按 4 级一色，与 TrackDetailViewModel 的归并保持一致。 */
        const val MERGED_LEVELS: Int = 4
    }
}
