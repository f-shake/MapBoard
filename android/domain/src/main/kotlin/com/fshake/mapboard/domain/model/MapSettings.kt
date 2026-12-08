package com.fshake.mapboard.domain.model

/**
 * 应用设置（与工程无关，单独一份文件）。
 *
 * 只有地图必需的最小集：旋转开关、瓦片缓存、最大比例尺、当前底图与自定义底图。
 * 轨迹、准星、常亮等属于后续环节，不在这里预留空字段。
 */
data class MapSettings(
    val canRotate: Boolean = false,
    /**
     * 地图左下角显示比例尺。
     *
     * 默认开：比例尺是“这一段大概多长”的参照；关掉是给不想让浮层占视野的人留的出口
     * （用户 2026-12-07 要求）。关掉只影响显示，缩放按钮照常可用。
     */
    val showScaleBar: Boolean = true,
    val tileCacheEnabled: Boolean = true,
    val tileCacheLimitMb: Int = DEFAULT_CACHE_LIMIT_MB,
    val maxScale: Double = DEFAULT_MAX_SCALE,
    val selectedBasemap: BasemapRef = BasemapRef.DEFAULT,
    val customBasemaps: List<CustomBasemap> = emptyList(),
    /**
     * 只用高精度来源记录轨迹。
     *
     * 关闭（默认）：三路定位都参与记录，按 `gps > fused > network` 粘滞选一个。
     * 打开：`network` 的采样只画蓝点、不落库；只有高精度来源消失时才真的没有点。
     */
    val onlyHighAccuracySource: Boolean = false,
    /** 速度显示单位：默认 km/h（野外看 km/h 更直观），可在设置页切到 m/s。 */
    val speedUnit: SpeedUnit = SpeedUnit.KILOMETERS_PER_HOUR,
    /**
     * 绘制/编辑时的顶点吸附。
     *
     * 默认开：野外画线经常要“贴到已有的路边”，关掉是少数情况（比如故意画一条平行线）。
     * 吸附源只取可见且允许捕捉的图层，见 A5 计划 §2.4。
     */
    val snappingEnabled: Boolean = true,
    /**
     * 图层面板里哪些分组是展开的。
     *
     * 纯界面习惯，不是图层配置：`layers.json` 里没有这个字段，塞进去等于给桌面端添一个
     * 它不认识的键（A6 计划 Q18）。
     */
    val expandedGroups: Set<String> = setOf(LayerGroups.UNGROUPED),
    /** 图层面板用“按分组”还是“按顺序”平铺；同样是界面习惯。 */
    val layersGrouped: Boolean = true,
    /**
     * 前台时屏幕常亮。
     *
     * 默认关：常亮是“野外一直盯着看”时才需要的，默认开会让所有人的待机都变短，
     * 而真正需要它的场景（骑行、徒步）用户自己会来打开。
     */
    val keepScreenOn: Boolean = false,
    /**
     * 退到后台满 [BACKGROUND_EXIT_SECONDS] 秒就退出应用。
     *
     * 默认关。记录轨迹或开着 FTP 时**不退出**（见 `MainActivity`）：那是用户明确要它
     * 在后台继续干的活，自动退出会把记录掐断。
     */
    val exitWhenBackgrounded: Boolean = false,
    /**
     * 最短记录距离（米）：位移小于它不落点。
     *
     * 默认 2 与 `TrackPointFilter` 的出厂值一致；0 表示“每个采样都记”。
     */
    val minRecordDistanceMeters: Int = DEFAULT_MIN_RECORD_DISTANCE_METERS,
    /** 最短记录时间间隔（秒）：两个落库点之间的最小间隔。 */
    val minRecordIntervalSeconds: Int = DEFAULT_MIN_RECORD_INTERVAL_SECONDS,
    /**
     * 轨迹常驻通知的重建周期（秒）。
     *
     * 默认 60（2026-12-08 起；此前 10）：通知里的用时只显示到分钟，秒数在两条通知之间
     * 根本不会变，10 秒重建一次纯属白耗电。
     */
    val notificationIntervalSeconds: Int = DEFAULT_NOTIFICATION_INTERVAL_SECONDS,
    /**
     * 用 Google Play 服务的融合定位代替应用自己的`LocationManager`注册。
     *
     * 默认关：关掉时定位完全走`AndroidLocationSource`的三路 provider（A10 起它的看门狗阈值
     * 是 90/45 秒，其余与 A9 一致）。
     * 打开：请求交给`FusedLocationProviderClient`——部分厂商 ROM 会掐掉应用自己向
     * `LocationManager`注册的后台定位（2026-12-08 小米14 实测：熄屏后注册还在、一个点都不送），
     * 而 Play 服务在系统里是白名单包。选源时若本机没有可用的 Play 服务会回落到`LocationManager`
     * （见`SwitchableLocationSource`）；运行期 GMS 失败不自动切源，按“等待定位”处理。
     */
    val useGoogleFusedLocation: Boolean = false,
) {
    companion object {
        const val DEFAULT_CACHE_LIMIT_MB: Int = 512
        const val DEFAULT_MAX_SCALE: Double = 100.0

        /** `maxScale` 的合法区间：下限来自 Esri（比例尺接近 0 没有意义），上限只是防手滑。 */
        val MAX_SCALE_RANGE: ClosedFloatingPointRange<Double> = 1.0..100_000.0

        const val DEFAULT_MIN_RECORD_DISTANCE_METERS: Int = 2
        const val DEFAULT_MIN_RECORD_INTERVAL_SECONDS: Int = 2
        const val DEFAULT_NOTIFICATION_INTERVAL_SECONDS: Int = 60

        /** 后台多久自动退出（秒）。写成常量而不是可配置：这一项没有第二种合理值。 */
        const val BACKGROUND_EXIT_SECONDS: Long = 60L

        val MIN_RECORD_DISTANCE_RANGE: IntRange = 0..100
        val MIN_RECORD_INTERVAL_RANGE: IntRange = 1..60
        val NOTIFICATION_INTERVAL_RANGE: IntRange = 1..60

        val DEFAULT: MapSettings = MapSettings()
    }
}
