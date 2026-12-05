package com.fshake.mapboard.data.basemap

import com.arcgismaps.arcgisservices.LevelOfDetail
import com.arcgismaps.geometry.Envelope
import com.arcgismaps.geometry.Point
import com.arcgismaps.geometry.SpatialReference
import com.arcgismaps.mapping.layers.CustomTiledLayer
import com.arcgismaps.mapping.layers.Layer
import com.arcgismaps.mapping.layers.TileImageFormat
import com.arcgismaps.mapping.layers.TileInfo
import com.fshake.mapboard.domain.model.BasemapSource
import com.fshake.mapboard.domain.tiles.TileUrlTemplate
import javax.inject.Inject
import timber.log.Timber

/**
 * 用 `CustomTiledLayer` 造底图图层。
 *
 * 为什么不用 `CustomWebTiledLayer`：那个类只接受 URL 模板，取字节、磁盘缓存、请求头全归 SDK，
 * 我们既没法控制缓存上限，也没法在断网时优先用缓存。这里把“要一张 z/x/y 的瓦片”
 * 交给 SDK，其余自己来。
 *
 * `TileInfo` 按 Web Mercator 的 256 像素金字塔手算：分辨率 = 156543.033928 / 2^level，
 * 比例尺 = 分辨率 × 96 dpi × 39.37（英寸→米）。
 */
class XyzTiledLayerFactory @Inject constructor(
    private val cache: FileTileCache,
    private val fetcher: TileFetcher,
) {

    fun create(source: BasemapSource, cacheEnabled: Boolean): Layer {
        val template = TileUrlTemplate.parse(source.urlTemplate)
            ?: throw IllegalArgumentException("底图地址缺少占位符：${source.urlTemplate}")
        val layer = CustomTiledLayer(tileInfo(), WORLD_EXTENT) { key ->
            val z = key.level
            val x = key.column
            val y = key.row
            if (cacheEnabled) {
                cache.read(source.cacheKey, z, x, y)?.let { return@CustomTiledLayer it }
            }
            val bytes = fetcher.fetch(template.url(z, x, y))
            if (bytes != null && cacheEnabled) {
                cache.write(source.cacheKey, z, x, y, bytes)
            }
            bytes
        }
        layer.name = source.name
        layer.id = source.cacheKey
        Timber.d("底图已建：%s（缓存=%s）", source.name, cacheEnabled)
        return layer
    }

    private fun tileInfo(): TileInfo {
        val levels = (0..MAX_LEVEL).map { level ->
            val resolution = WEB_MERCATOR_RESOLUTION / Math.pow(2.0, level.toDouble())
            LevelOfDetail(level, resolution, resolution * DPI * INCH_TO_METER)
        }
        return TileInfo(
            dpi = DPI.toInt(),
            format = TileImageFormat.Png,
            levelsOfDetail = levels,
            // 原点必须是“左上述”(-20037508.34, +20037508.34)：
            // 写成正的 X 会让所有瓦片整体偏移，SDK 只会要到 z0
            origin = Point(-WORLD_EXTENT_HALF, WORLD_EXTENT_HALF, webMercator()),
            spatialReference = webMercator(),
            tileWidth = TILE_SIZE,
            tileHeight = TILE_SIZE,
        )
    }

    private fun webMercator(): SpatialReference = SpatialReference.webMercator()

    companion object {
        const val TILE_SIZE = 256
        const val MAX_LEVEL = 19
        const val DPI = 96.0
        const val INCH_TO_METER = 0.0254

        /** 第 0 级每像素代表的地面距离（Web Mercator，单位米）。 */
        const val WEB_MERCATOR_RESOLUTION = 156543.03392804097

        /** Web Mercator 世界范围的半宽。 */
        const val WORLD_EXTENT_HALF = 20037508.342789244

        val WORLD_EXTENT: Envelope = Envelope(
            -WORLD_EXTENT_HALF,
            -WORLD_EXTENT_HALF,
            WORLD_EXTENT_HALF,
            WORLD_EXTENT_HALF,
            -1.0,
            -1.0,
            -1.0,
            -1.0,
            SpatialReference.webMercator(),
        )
    }
}
