package com.fshake.mapboard.ui

import com.fshake.mapboard.R
import com.fshake.mapboard.domain.track.GpxFormat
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
 * 轨迹速度：统一给 km/h。
 *
 * 野外看 km/h 更直观（现版浮条两种都给，但一个数字旁边挂两个单位只会更难读）；
 * GPX 里仍然只存 m/s 的派生值，两种口径互不干扰。
 */
fun trackSpeedText(metersPerSecond: Double?): UiText =
    if (metersPerSecond == null || !metersPerSecond.isFinite()) {
        UiText.Res(R.string.track_unit_unknown)
    } else {
        UiText.Res(R.string.track_unit_kmh, listOf(oneDecimal(metersPerSecond * 3.6)))
    }

/** 时长没有单位歧义，直接给 `hh:mm:ss`。 */
fun trackDurationText(millis: Long): String = GpxFormat.formatDuration(millis)

fun trackPointsText(count: Int): UiText = UiText.Res(R.string.track_unit_points, listOf(count))

private fun oneDecimal(value: Double): String = String.format(Locale.US, "%.1f", value)
