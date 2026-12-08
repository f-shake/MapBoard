package com.fshake.mapboard.data.location

import android.location.Location
import com.fshake.mapboard.domain.model.LocationSample
import java.time.Instant

/**
 * 两条定位实现（`AndroidLocationSource` 与 `GmsFusedLocationSource`）共用的调参与换算。
 *
 * 为什么必须共用而不是各写一份：删注册/重注册的节拍、缓冲槽数、退避曲线、采样映射，
 * 只要有一条分叉，“两条路行为一致”就只是句口号。A10 第一次同时改两边的阈值时已经出现过
 * 这种风险（复核指出 10 个常量重复）——现在只有这一份。
 */
internal object LocationTuning {
    /** 1 秒一次：比采点下限（2 秒）密，落不落库交给采点策略。 */
    const val UPDATE_INTERVAL_MS = 1_000L

    /** 不设位移门限：静止时也要能拿到采样喂蓝点。 */
    const val MIN_UPDATE_DISTANCE_M = 0f

    /** 采样缓冲槽数：约 1 分钟的 1 Hz 采样。 */
    const val SAMPLE_BUFFER = 64

    /** 订阅者全部消失后多久注销注册：够覆盖“停记录→立刻重开”这种瞬时切换。 */
    const val SHARE_STOP_TIMEOUT_MS = 5_000L

    /** 定位不可用时的重试间隔起点；每次失败翻倍，封顶 [RETRY_MAX_MS]。 */
    const val RETRY_BASE_MS = 1_000L

    const val RETRY_MAX_MS = 30_000L

    /** 陈旧看门狗的检查节拍。 */
    const val STALE_WATCHDOG_CHECK_MS = 10_000L

    /**
     * 供过点之后多久没有采样就判定“注册/投递已经不在”。
     *
     * 45 秒（A10 起；A7.2 定的是 120 秒）：正常 1 秒一颗，四十五秒一颗都没有只能是投递被掐；
     * 实测重建注册能立刻换回一小批点，越早发现越少丢路。
     */
    const val STALE_TIMEOUT_MS = 45_000L

    /**
     * 首点之前的耐心上限：过了它仍一颗点都没有，才重建一次注册。
     *
     * 90 秒（A10 起；A7.2 定的是 300 秒）：GPS 冷启动、地下车库、室内靠窗都可能要一两分钟
     * 才出首点，90 秒仍覆盖大多数真实捕获；300 秒则会把“注册从一开始就没生效”当成搜星，
     * 小米14 上表现为开记录后四分多钟没有任何点。
     */
    const val FIRST_FIX_GRACE_MS = 90_000L

    /** 陈旧后的重试延迟：重新订阅即重新注册，不需要退避。 */
    const val STALE_RETRY_DELAY_MS = 1_000L
}

/** 指数退避：1s、2s、4s、8s、16s、30s、30s……（`attempt` 从 0 起）。 */
internal fun retryDelayMillis(attempt: Long): Long {
    val shift = attempt.coerceAtMost(5L).toInt()
    return minOf(LocationTuning.RETRY_BASE_MS shl shift, LocationTuning.RETRY_MAX_MS)
}

/**
 * 框架定位 → 领域采样。
 *
 * 缺项一律 null，不拿 0 冒充“有值”；`verticalAccuracy` 报 0 表示“不知道”，同样按 null。
 *
 * [blankProvider] 用于“provider 名为空”的兜底：融合定位在某些 GMS 版本上不给 provider，
 * 而设置里的“只用高精度来源”只认 `gps`/`fused`——留空会让每一颗点都被判成低精度来源丢掉。
 * LocationManager 那条路不需要兜底（传 null，空名就保持空名）。
 */
internal fun Location.toSample(blankProvider: String? = null): LocationSample = LocationSample(
    latitude = latitude,
    longitude = longitude,
    altitudeMeters = if (hasAltitude()) altitude else null,
    accuracyMeters = if (hasAccuracy()) accuracy else null,
    speedMps = if (hasSpeed()) speed.toDouble() else null,
    bearingDegrees = if (hasBearing()) bearing.toDouble() else null,
    timeUtc = Instant.ofEpochMilli(time),
    provider = (provider ?: "").takeIf { it.isNotBlank() } ?: blankProvider.orEmpty(),
    verticalAccuracyMeters = if (hasVerticalAccuracy()) verticalAccuracyMeters.takeIf { it > 0f } else null,
)
