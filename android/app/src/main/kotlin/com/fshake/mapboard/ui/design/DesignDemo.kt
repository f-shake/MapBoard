package com.fshake.mapboard.ui.design

import androidx.compose.runtime.mutableStateOf
import com.fshake.mapboard.domain.model.GnssSnapshot
import com.fshake.mapboard.domain.model.TrackPointInfo
import com.fshake.mapboard.domain.model.TrackSession
import com.fshake.mapboard.domain.model.TrackSessionState
import com.fshake.mapboard.domain.model.TrackStats
import com.fshake.mapboard.domain.model.TrackStatus
import com.fshake.mapboard.domain.track.TrackColorScale
import com.fshake.mapboard.ui.track.BarometerUi
import com.fshake.mapboard.ui.track.TrackRowUi
import com.fshake.mapboard.ui.track.TrackUiState
import java.time.Instant

/**
 * 设计演示数据（仅 debug 可用）。
 *
 * 为什么要有它：A4.1 是界面批次，但真实轨迹需要出门走一段才有数据。演示模式把“记录中 /
 * 空闲 / 有历史列表 / 有卫星与气压”这些状态直接灌进界面，好在地图上评审视觉效果，
 * 不必先造一条真轨迹。
 *
 * 开关只由 `adb shell am start … --ez design_demo true` 打开，且 [MainActivity] 里用
 * `BuildConfig.DEBUG` 守住；release 包不受影响。
 */
object DesignDemo {

    /** adb extra 的键。 */
    const val EXTRA_ENABLED: String = "design_demo"

    /** 是否处于演示模式。用 Compose 状态，切换时界面自动重组。 */
    val enabled = mutableStateOf(false)

    /** 演示里“是否正在记录”，横幅的停止按钮会切到 false，抽屉的开始按钮切回来。 */
    val recording = mutableStateOf(true)

    private val startedAt: Instant = Instant.parse("2026-12-05T10:30:12Z")

    private val demoStats = TrackStats(
        pointCount = 756,
        distanceMeters = 1523.4,
        durationMillis = 1_512_000L,
        currentSpeedMps = 1.5,
        maxSpeedMps = 2.6,
        avgSpeedMps = 1.01,
        ascentMeters = 18.4,
        lastAccuracyMeters = 3.5f,
    )

    private val gnss = GnssSnapshot(satellitesInView = 12, satellitesInFix = 9)

    private val barometer = BarometerUi(pressureHpa = 1013.2, deltaMeters = -1.5)

    private val rows = listOf(
        TrackRowUi(
            id = 3,
            name = "20261205-163946",
            startedText = "12-05 16:39",
            pointCount = 286,
            distanceMeters = 1242.0,
            durationMillis = 1_180_000L,
            unfinished = false,
            gpxMissing = false,
            gpxBytes = 39_212L,
        ),
        TrackRowUi(
            id = 2,
            name = "20261205-143012",
            startedText = "12-05 14:30",
            pointCount = 756,
            distanceMeters = 1523.4,
            durationMillis = 1_512_000L,
            unfinished = true,
            gpxMissing = false,
            gpxBytes = null,
        ),
        TrackRowUi(
            id = 1,
            name = "20261205-101500",
            startedText = "12-05 10:15",
            pointCount = 812,
            distanceMeters = 2410.0,
            durationMillis = 2_040_000L,
            unfinished = false,
            gpxMissing = true,
            gpxBytes = null,
        ),
    )

    /** 与 `TrackViewModel` 用同一个色带生成器，图例颜色才和真轨迹一致。 */
    private val legend: List<Int> = TrackColorScale().legendColors()

    /** 记录态与空闲态共用的一份演示状态；差别只在会话状态与列表。 */
    fun state(recording: Boolean): TrackUiState = TrackUiState(
        session = if (recording) {
            TrackSessionState.Recording(
                session = TrackSession(
                    id = 2,
                    name = "20261205-143012",
                    startedAtUtc = startedAt,
                    endedAtUtc = null,
                    status = TrackStatus.RECORDING,
                    stats = demoStats,
                    gpxFile = null,
                ),
                resumed = false,
            )
        } else {
            TrackSessionState.Idle
        },
        stats = demoStats,
        liveStats = demoStats,
        sessions = rows,
        selectedId = if (recording) 2 else null,
        legend = legend,
        legendRange = 3.2..9.8,
        gnss = gnss,
        barometer = barometer,
        follow = false,
    )

    /** 点地图时气泡里显示的那个点。 */
    fun pointInfo(seq: Int = 421): TrackPointInfo = TrackPointInfo(
        seq = seq,
        timeUtc = startedAt.plusSeconds(seq * 2L),
        speedMps = 1.5,
        altitudeMeters = 12.3,
        accuracyMeters = 3.5f,
        distanceMeters = 523.4,
    )
}
