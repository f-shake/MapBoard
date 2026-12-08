package com.fshake.mapboard.ui

import com.fshake.mapboard.R
import com.fshake.mapboard.domain.model.SpeedUnit
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 字节数的人类可读形式：1023 B / 1.0 KiB / 103.0 MiB / 1.2 GiB（1024 进制，一位小数）。
 *
 * 用 1024 进制而不是 1000：这些数字来自文件系统与 zip 包，和系统“文件大小”里的数字
 * 保持一致，用户才不会觉得对不上。固定 [Locale.US]：小数点不能跟着系统语言变成逗号，
 * 否则“1,2 MiB”会被当成 1.2 MiB 与 1 与 2 三种意思。
 */
fun formatBytes(bytes: Long): String = when {
    bytes < KIB -> "$bytes B"
    bytes < MIB -> formatUnit(bytes, KIB, "KiB")
    bytes < GIB -> formatUnit(bytes, MIB, "MiB")
    else -> formatUnit(bytes, GIB, "GiB")
}

private const val KIB = 1024L
private const val MIB = KIB * 1024L
private const val GIB = MIB * 1024L

private fun formatUnit(bytes: Long, unit: Long, suffix: String): String =
    String.format(Locale.US, "%.1f %s", bytes.toDouble() / unit, suffix)

/**
 * 轨迹里程：1 km 以下用米、以上用一位小数的公里。
 *
 * 返回 [UiText] 而不是 String：单位文案属于界面，必须走 `strings.xml`；
 * ViewModel 只描述“哪一条 + 参数”，到 Compose 里才取字符串。
 */
fun trackDistanceText(meters: Double): UiText =
    if (meters >= 1_000.0) {
        UiText.Res(R.string.track_unit_km, listOf(oneDecimal(meters / 1_000.0)))
    } else {
        UiText.Res(R.string.track_unit_m, listOf(meters.roundToInt().toString()))
    }

/**
 * 轨迹速度：按设置给一种单位（默认 km/h），一位小数。
 *
 * 原 MAUI 版浮条同时给 `x.x m/s` 与 `y.y km/h` 两种，一个数字后面跟两个单位更难读；
 * 单位由设置页决定，这里只负责格式化。
 */
fun trackSpeedText(
    metersPerSecond: Double?,
    unit: SpeedUnit = SpeedUnit.KILOMETERS_PER_HOUR,
): UiText =
    if (metersPerSecond == null || !metersPerSecond.isFinite()) {
        UiText.Res(R.string.track_unit_unknown)
    } else if (unit == SpeedUnit.METERS_PER_SECOND) {
        UiText.Res(R.string.track_unit_mps, listOf(oneDecimal(metersPerSecond)))
    } else {
        UiText.Res(R.string.track_unit_kmh, listOf(oneDecimal(metersPerSecond * 3.6)))
    }

/**
 * 轨迹时长（界面口径）：不足 1 小时只显示 `mm:ss`，有小时用 `h:mm:ss`（小时不补零，
 * 到 10 小时自然两位）。
 *
 * 与 GPX 里的时长（[GpxFormat.formatDuration] 的 `HH:MM:SS`）分开：GPX 是元数据、要定长；
 * 界面上的时间越短越好，`00:25:12` 在底栏里既宽又像“从零开始”，`25:12` 才是用户读得懂的量。
 */
fun trackDurationText(millis: Long): String {
    val totalSeconds = (millis / 1000).coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.ROOT, "%02d:%02d", minutes, seconds)
    }
}

fun trackPointsText(count: Int): UiText = UiText.Res(R.string.track_unit_points, listOf(count))

/**
 * 通知栏的用时：只到分钟。
 *
 * 通知每 60 秒才重建一次，秒数在两条通知之间根本不会变；写进通知里既占位置又让人误以为
 * “卡住了”。用户 2026-12-08 要求：通知栏时间显示到分钟即可，刷新也不必太勤。
 *
 * 不足 1 分钟显示“0分”而不是“不到1分”：初看会嫌它没动，但一分钟后就正常了，
 * 比一句啰嗦的提示更省事。
 */
fun notificationDurationText(millis: Long): UiText {
    // 分钟数最多到 Int 量级（2^31 分钟≈4000 年），转 Int 是为了与其它文案的 %d 参数同类型
    val totalMinutes = (millis / 60_000).coerceAtLeast(0).toInt()
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return if (hours > 0) {
        UiText.Res(R.string.track_duration_hours_minutes, listOf(hours, minutes))
    } else {
        UiText.Res(R.string.track_duration_minutes, listOf(minutes))
    }
}

/**
 * 量算长度：1 km 以下用米、以上用一位小数的公里（与轨迹里程同一套阈值）。
 *
 * 单独一个函数而不是复用 [trackDistanceText]：量算结果经常只有几米到几十米，
 * 这里要保留整数米，而轨迹里程的语义不同（未来若要改口径，两者不该互相牵连）。
 */
fun measureLengthText(meters: Double): UiText =
    if (meters >= 1_000.0) {
        UiText.Res(R.string.track_unit_km, listOf(oneDecimal(meters / 1_000.0)))
    } else {
        UiText.Res(R.string.track_unit_m, listOf(meters.roundToInt().toString()))
    }

/** 量算面积：1 km² 以下用 m²，以上用一位小数的 km²。 */
fun measureAreaText(squareMeters: Double): UiText =
    if (squareMeters >= 1_000_000.0) {
        UiText.Res(R.string.measure_unit_km2, listOf(oneDecimal(squareMeters / 1_000_000.0)))
    } else {
        UiText.Res(R.string.measure_unit_m2, listOf(squareMeters.roundToInt().toString()))
    }

/**
 * 经纬度：小数 6 位。
 *
 * 6 位约等于 0.1 米，是这个应用里能用到的最细粒度（点选容差都有 10dp），再多就是噪声；
 * 固定 [Locale.US]：小数点不能跟着系统语言变成逗号。
 */
fun coordinateText(degrees: Double): String = String.format(Locale.US, "%.6f", degrees)

/** 方向角：整数度 + 度数符号；没有方向（静止、设备不报）时给一个破折号。 */
fun headingText(degrees: Double?): String =
    if (degrees == null || !degrees.isFinite()) UNKNOWN_VALUE else "${degrees.roundToInt()}°"

/** 数值缺失时的占位符：与轨迹面板其它格子保持一致。 */
const val UNKNOWN_VALUE: String = "—"

private fun oneDecimal(value: Double): String = String.format(Locale.US, "%.1f", value)
