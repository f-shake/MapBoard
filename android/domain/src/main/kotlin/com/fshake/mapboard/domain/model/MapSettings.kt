package com.fshake.mapboard.domain.model

/**
 * 应用设置（与工程无关，单独一份文件）。
 *
 * 只有地图必需的最小集：旋转开关、瓦片缓存、最大比例尺、当前底图与自定义底图。
 * 轨迹、准星、常亮等属于后续环节，不在这里预留空字段。
 */
data class MapSettings(
    val canRotate: Boolean = false,
    val tileCacheEnabled: Boolean = true,
    val tileCacheLimitMb: Int = DEFAULT_CACHE_LIMIT_MB,
    val maxScale: Double = DEFAULT_MAX_SCALE,
    val selectedBasemap: BasemapRef = BasemapRef.DEFAULT,
    val customBasemaps: List<CustomBasemap> = emptyList(),
) {
    companion object {
        const val DEFAULT_CACHE_LIMIT_MB: Int = 512
        const val DEFAULT_MAX_SCALE: Double = 100.0

        /** `maxScale` 的合法区间：下限来自 Esri（比例尺接近 0 没有意义），上限只是防手滑。 */
        val MAX_SCALE_RANGE: ClosedFloatingPointRange<Double> = 1.0..100_000.0

        val DEFAULT: MapSettings = MapSettings()
    }
}
