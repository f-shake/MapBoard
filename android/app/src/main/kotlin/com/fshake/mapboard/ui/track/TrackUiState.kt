package com.fshake.mapboard.ui.track

import com.fshake.mapboard.domain.error.TrackError
import com.fshake.mapboard.domain.model.GnssSnapshot
import com.fshake.mapboard.domain.model.SpeedUnit
import com.fshake.mapboard.domain.model.TrackPointInfo
import com.fshake.mapboard.domain.model.TrackSessionState
import com.fshake.mapboard.domain.model.TrackStats
import com.fshake.mapboard.ui.UiText
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 气压计的两项读数。
 *
 * [pressureHpa] 是绝对气压，[deltaMeters] 是相对本轨迹第一个有气压读数的点的高差。
 * 两者分开存、分开显示：用户要求“仅保存气压绝对值以及相对第一个点的高度差”，不拿它
 * 去改 GPS 海拔。
 */
data class BarometerUi(
    val pressureHpa: Double,
    val deltaMeters: Double,
)

/**
 * 点轨迹时弹出的气泡。
 *
 * 锚点用 dp（Compose 的 offset 收 dp）：Esri 的点击回调给的是像素，换算由宿主做——
 * ViewModel 不碰 density。
 */
data class TrackCalloutUi(
    val anchorXDp: Float,
    val anchorYDp: Float,
    val info: TrackPointInfo,
)

/**
 * 待分享的 GPX。
 *
 * 界面拿到它就去发 `ACTION_SEND`，发完必须立刻清掉（`TrackViewModel.clearShare`）——
 * 它留在状态里的话，每次重组都会再弹一次系统分享面板。
 */
data class ShareFileUi(
    val uri: String,
    val fileName: String,
    val mimeType: String,
)

/**
 * 轨迹抽屉与浮条的展示状态。
 *
 * [session] 直接复用领域状态而不是自己再翻译一遍：记录可能被通知栏、系统时长上限或前台
 * 服务销毁改掉，界面只有认同一个状态机才不会出现“按钮说在记录、库说已停止”。
 *
 * [legend] 与 [legendRange] 分开：前者是固定的 6 个取样色块（配色只由
 * `TrackColorScale` 决定，与本节数据无关），后者是本节 5%/95% 分位算出的两端 km/h。
 * 没有速度样本时 [legendRange] 为 null——图例画出来却没有数字，等于告诉用户一个假区间。
 */
data class TrackUiState(
    val session: TrackSessionState = TrackSessionState.Idle,
    val stats: TrackStats? = null,
    /**
     * 仓储的实时统计，**从不**被“正在看哪条轨迹”影响。
     *
     * 与 [stats] 分开是因为两者语义不同：面板显示的是“当前这张卡片对应的轨迹”（记录中点开
     * 历史轨迹时是那条历史的数字）；而记录态浮条是“正在记录”的唯一指示，它必须显示实时数字。
     * 早先两者共用一个字段，点开历史轨迹后浮条会显示那条历史轨迹的统计并冻住。
     */
    val liveStats: TrackStats? = null,
    val sessions: List<TrackRowUi> = emptyList(),
    val selectedId: Long? = null,
    val legend: List<Int> = emptyList(),
    val legendRange: ClosedFloatingPointRange<Double>? = null,
    val follow: Boolean = false,
    val leftover: TrackRowUi? = null,
    /** 启动时发现未完成会话、需要问用户要不要接着记（D11）。 */
    val leftoverPrompt: Boolean = false,
    val busy: Boolean = false,
    val message: UiText? = null,
    val error: TrackError? = null,
    val pendingStartBlocked: Boolean = false,
    /** GNSS 卫星状态；null = 不在记录，或设备没有 GPS 硬件（界面整格不显示）。 */
    val gnss: GnssSnapshot? = null,
    /** 气压读数；null = 无传感器或还没有读数（界面整格不显示）。 */
    val barometer: BarometerUi? = null,
    /** 速度显示单位（跟随设置），抽屉/气泡/图例统一用它。 */
    val speedUnit: SpeedUnit = SpeedUnit.KILOMETERS_PER_HOUR,
    /** 点中轨迹点后的气泡；null = 没有气泡。 */
    val callout: TrackCalloutUi? = null,
    /** 待分享的文件；界面发出去之后立刻清空。 */
    val shareFile: ShareFileUi? = null,
    /** 当前**已显示**在地图上的轨迹（可以同时多条）。 */
    val visibleIds: Set<Long> = emptySet(),
) {
    /** 正在记录（含续记）。浮条据此决定显不显示。 */
    val recording: Boolean get() = session is TrackSessionState.Recording

    /** 已请求停止、正在收尾：按钮要立刻禁用，重复点会生成两次文件。 */
    val stopping: Boolean get() = session == TrackSessionState.Stopping
}

/**
 * 历史列表里的一行。
 *
 * 只放数字与已格式化的时间，单位文案留给 Compose 用 `track_unit_*` 拼：ViewModel 里写死
 * “km”“点”等于绕开 `strings.xml`，换语言时必然漏掉。[unfinished] 与 [gpxMissing] 是两种
 * 不同的“不完整”，列表里要分别标出来——前者还能续记，后者只能重试生成。
 */
data class TrackRowUi(
    val id: Long,
    val name: String,
    val startedText: String,
    val pointCount: Int,
    val distanceMeters: Double,
    val durationMillis: Long,
    val unfinished: Boolean,
    val gpxMissing: Boolean,
    /** 私有 GPX 的字节数；null = 文件不存在（或还没生成）。列表行据此显示大小。 */
    val gpxBytes: Long? = null,
)

/**
 * 列表里的开始时间：“12-05 14:30”。
 *
 * 按设备时区显示（用户对照的是自己手表上的时间），[zone] 可注入是为了让单测不依赖跑测试
 * 那台机器的时区。不显示年份：轨迹是最近几十条，省下的宽度留给名称。
 */
fun formatTrackTime(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    TRACK_TIME_FORMATTER.withZone(zone).format(Instant.ofEpochMilli(millis))

private val TRACK_TIME_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.US)
