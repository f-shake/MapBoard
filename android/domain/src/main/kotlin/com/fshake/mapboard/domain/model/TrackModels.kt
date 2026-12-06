package com.fshake.mapboard.domain.model

import java.time.Instant

/**
 * 一次原始定位采样。
 *
 * 时间一律 UTC：现版 MAUI 把本地时间当 UTC 写出（`Z` 是字面量），A4 不再重复这个错。
 * 精度可能为 null（部分 provider 不报），处理方要把 null 当作“未知”而不是“很好”。
 */
data class LocationSample(
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double?,
    val accuracyMeters: Float?,
    val speedMps: Double?,
    val bearingDegrees: Double?,
    val timeUtc: Instant,
    /** provider 名（`gps`/`fused`/`network`），只用于诊断与日志。 */
    val provider: String,
    /**
     * 垂直精度（米）。API 26 起框架提供，部分 provider 报 0 表示“不知道”。
     *
     * 单独存一列而不是并进 [accuracyMeters]：水平精度决定这个点该不该落库，
     * 垂直精度只影响海拔可不可信，两者混在一起会让过滤策略误判。
     */
    val verticalAccuracyMeters: Float? = null,
)

/** 地图上的一个坐标，叠加层与几何计算用。 */
data class GeoPoint(val latitude: Double, val longitude: Double)

/**
 * 落库与写 GPX 的一个点。
 *
 * [seq] 在会话内从 1 递增，既是主键的一半，也保证导出顺序与记录顺序一致
 * （不能依赖时间排序：系统时间被改过时时间戳会不单调）。
 */
data class TrackPoint(
    val seq: Int,
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double?,
    val accuracyMeters: Float?,
    val speedMps: Double?,
    val timeUtc: Instant,
    /**
     * 这个点是否要在**图上断线**（GPX 的 `trkseg` 断段、叠加层不连线）。
     *
     * 只在“两个点之间确实隔着一次不可信的跳跃”时为真：来源切换但两边位置接近时不需要断，
     * 断了反而在轨迹上留一个洞。与 [skipDistance] 分开是 A5 的事（v4 库结构）：
     * 前者管画线，后者管统计，两者常常同时为真，但不是一回事。
     */
    val startsSegment: Boolean = false,
    /**
     * 这个点是否要**跳过与上一点的距离**（实时统计与停止后重算都看它）。
     *
     * 默认跟随 [startsSegment]：断线处一定不能算距离；而“只跳过距离、不断线”的情况
     * （换来源但两点靠得很近）由记录时显式置真。
     */
    val skipDistance: Boolean = startsSegment,
    /** 垂直精度（米）；null = provider 没报。 */
    val verticalAccuracyMeters: Float? = null,
    /**
     * 绝对气压（hPa）。
     *
     * 与 [altitudeMeters] 独立保存：GPS 海拔是几何量，气压海拔是相对量，两者偏差可以到
     * 几十米。用户要的是“两个都留着”，不是“用气压替换 GPS 海拔”。
     */
    val pressureHpa: Double? = null,
    /** 相对本会话第一个有气压读数的点的高差（米）；该点为 0.0，之后按标准大气换算。 */
    val pressureDeltaMeters: Double? = null,
) {
    fun asGeoPoint(): GeoPoint = GeoPoint(latitude, longitude)
}

/**
 * 会话的统计。
 *
 * 记录中是“截至目前”，停止时是最终值：停止时按库里的点重算一次，
 * 保证面板数字与 GPX 内容一致，而不是信任内存里的累计值。
 */
data class TrackStats(
    val pointCount: Int,
    val distanceMeters: Double,
    val durationMillis: Long,
    val currentSpeedMps: Double?,
    val maxSpeedMps: Double?,
    val avgSpeedMps: Double?,
    val ascentMeters: Double,
    val lastAccuracyMeters: Float?,
) {
    companion object {
        val Empty = TrackStats(
            pointCount = 0,
            distanceMeters = 0.0,
            durationMillis = 0L,
            currentSpeedMps = null,
            maxSpeedMps = null,
            avgSpeedMps = null,
            ascentMeters = 0.0,
            lastAccuracyMeters = null,
        )
    }
}

/** 会话在库里的状态。已删除靠 `deletedAtUtc` 表达，不进枚举。 */
enum class TrackStatus {
    /** 还在写点（进程被杀会留下这种会话，重开后可以续记）。 */
    RECORDING,

    /** 已停止、已定稿。 */
    COMPLETED,
}

/**
 * 一条轨迹会话。
 *
 * [name] 同时是 GPX 的文件名基名（如 `20261205-143012`）；[gpxFile] 为 null
 * 表示“已经结束但文件没生成成功”，面板要能提示并允许重试，而不是当作丢数据。
 */
data class TrackSession(
    val id: Long,
    val name: String,
    val startedAtUtc: Instant,
    val endedAtUtc: Instant?,
    val status: TrackStatus,
    val stats: TrackStats,
    val gpxFile: String?,
    /**
     * 私有 GPX 的字节数；null = 文件不存在（没生成、或已被清掉）。
     *
     * 由列表查询时现读一次 `File.length()`，不建库列：文件大小是派生事实，
     * 存进库里会与磁盘真实情况漂移（手工删了文件、重试生成换了大小）。
     */
    val gpxBytes: Long? = null,
)

/** 打开一条历史轨迹需要的全部数据。 */
data class TrackGeometry(
    val points: List<TrackPoint>,
    val stats: TrackStats,
)

/**
 * 速度色带的两端与分级。
 *
 * [minKmh]/[maxKmh] 是本节轨迹的 5%/95% 分位，不是绝对阈值——不同交通方式的
 * 速度区间差别很大，绝对阈值会让“全程走路”的轨迹整条一个颜色。
 */
data class SpeedScale(
    val minKmh: Double,
    val maxKmh: Double,
    val levels: Int = 32,
    val stationaryKmh: Double = 0.5,
)
