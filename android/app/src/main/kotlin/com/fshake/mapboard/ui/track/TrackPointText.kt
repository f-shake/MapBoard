package com.fshake.mapboard.ui.track

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.fshake.mapboard.R
import com.fshake.mapboard.domain.model.SpeedUnit
import com.fshake.mapboard.domain.model.TrackPointInfo
import com.fshake.mapboard.ui.resolve
import com.fshake.mapboard.ui.trackDistanceText
import com.fshake.mapboard.ui.trackSpeedText
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/** 气泡标题：该点的时间，按设备时区显示（用户对照的是手表上的时间）。 */
fun formatTrackPointTime(instant: Instant, zone: ZoneId = ZoneId.systemDefault()): String =
    POINT_TIME_FORMATTER.withZone(zone).format(instant)

/**
 * 气泡里的四行：速度 / 海拔 / 距离 / 精度。
 *
 * 速度走 [trackSpeedText]（与抽屉、图例、通知同一套单位设置）：原 MAUI 版并排给
 * `x.x m/s` 与 `y.y km/h`，读数时要在两个数字之间换算，用户明确不要这种做法。
 * 无值时显示一条横线而不是 0——0 是一个“读数”，不是“没有”。
 */
@Composable
fun trackPointInfoRows(info: TrackPointInfo, speedUnit: SpeedUnit): List<Pair<String, String>> {
    val unknown = stringResource(R.string.track_unit_unknown)
    val speed = if (info.speedMps == null) {
        unknown
    } else {
        trackSpeedText(info.speedMps, speedUnit).resolve()
    }
    val altitude = info.altitudeMeters?.let {
        stringResource(R.string.track_unit_m, oneDecimal(it))
    } ?: unknown
    val accuracy = info.accuracyMeters?.let {
        stringResource(R.string.track_unit_m, oneDecimal(it.toDouble()))
    } ?: unknown
    return listOf(
        stringResource(R.string.track_point_speed) to speed,
        stringResource(R.string.track_point_altitude) to altitude,
        stringResource(R.string.track_point_distance) to trackDistanceText(info.distanceMeters).resolve(),
        stringResource(R.string.track_point_accuracy) to accuracy,
    )
}

private fun oneDecimal(value: Double): String =
    String.format(Locale.US, "%.1f", if (abs(value) < 0.05) 0.0 else value)

private val POINT_TIME_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)
