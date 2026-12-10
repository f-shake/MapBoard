package com.fshake.mapboard.ui.track

import com.fshake.mapboard.domain.error.TrackError
import com.fshake.mapboard.domain.model.GnssSnapshot
import com.fshake.mapboard.domain.model.LocationSample
import com.fshake.mapboard.domain.model.SpeedUnit
import com.fshake.mapboard.domain.model.TrackPointInfo
import com.fshake.mapboard.domain.model.TrackSessionState
import com.fshake.mapboard.domain.model.TrackStats
import com.fshake.mapboard.domain.track.ProfileAxis
import com.fshake.mapboard.domain.track.TrackProfile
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
 * 详情页图表的状态；null = 还没算出来。
 *
 * 放在状态里而不是页面的 `remember`：转屏、进程重建之后分段与横轴的选择不该被一次重组抹掉。
 *
 * [cursorFraction] 是游标在横轴上的比例（0..1），null 表示没在拖——画面上既要画线，
 * 预览地图上还要按它高亮那颗点，所以它必须能被 viewModel 读到。
 */
data class TrackChartUi(
    /** 横轴口径；初值取剖面给的建议（里程太短时是时间）。 */
    val axis: ProfileAxis = ProfileAxis.DISTANCE,
    val cursorFraction: Float? = null,
)

/** 图表当前在画哪一条曲线。 */
enum class ChartTab {
    SPEED,
    ALTITUDE,
}

/**
 * 点轨迹时弹出的气泡。
 *
 * 只存**被点中那颗点的信息**：卡片现在是固定位置（用户可拖动），不再按视点重算屏幕坐标，
 * 所以不需要经纬度——“到底指哪一颗点”由地图上的绿色圆环标志回答
 * （A7.3 撤回了 A7.1 的“卡片跟着地图走”）。
 *
 * [trackId] 是这条点所属的轨迹层 id：隐藏/删除某条轨迹时要知道气泡是不是该跟着收掉，
 * 否则关掉 A 的线、A 的圆环没了，卡片却还挂在那儿。
 */
data class TrackCalloutUi(
    val info: TrackPointInfo,
    val trackId: String = "",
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
 * **“看不看哪条轨迹”只有一根轴：[visibleIds]。** 没有“选中/主轨迹”这层概念——列表每行
 * 一个显示开关，点了就画、再点就收，地图上的线与列表里的开关是同一件事（A13，用户
 * 2026-12-10 裁决）。早先的 `selectedId` 同时兼着“画不画”“列表哪行高亮”“面板看谁的统计”
 * 三件事，任何一处移动都会让三者各说各话。
 *
 * [session] 直接复用领域状态而不是自己再翻译一遍：记录可能被通知栏、系统时长上限或前台
 * 服务销毁改掉，界面只有认同一个状态机才不会出现“按钮说在记录、库说已停止”。
 */
data class TrackUiState(
    val session: TrackSessionState = TrackSessionState.Idle,
    /**
     * **记录中的实时统计**，空闲态为 null。
     *
     * 它只属于记录态：抽屉上半的数字就是“我正在记的这条”。想看某条历史轨迹的统计去详情页
     * （那边自己读库，不经过本状态机）。
     */
    val stats: TrackStats? = null,
    val sessions: List<TrackRowUi> = emptyList(),
    /** 当前**已显示**在地图上的轨迹；加入即画、移出即清，与 `MapRuntime.trackLayers` 的键一致。 */
    val visibleIds: Set<Long> = emptySet(),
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
    /** 速度显示单位（跟随设置），抽屉/气泡统一用它。 */
    val speedUnit: SpeedUnit = SpeedUnit.KILOMETERS_PER_HOUR,
    /** 点中轨迹点后的气泡；null = 没有气泡。 */
    val callout: TrackCalloutUi? = null,
    /** 待分享的文件；界面发出去之后立刻清空。 */
    val shareFile: ShareFileUi? = null,
    /**
     * 最近一次原始采样（不论是否落库）。
     *
     * 只为了取方向与精度：`TrackPoint` 里没有方向（库与 GPX 都不存），而口径一致的“当前朝向”
     * 只有 `LocationSample` 才有。
     */
    val liveFix: LocationSample? = null,
    /**
     * 详情页图表用的剖面（速度/海拔曲线）。
     *
     * 只由 `TrackDetailViewModel` 写；抽屉状态机从不碰它——那边不再有“查看某条轨迹”这回事。
     */
    val chartProfile: TrackProfile? = null,
    /** 详情页图表的状态；null = 还没有图表（详情页还没加载完）。 */
    val chart: TrackChartUi? = null,
) {
    /** 正在记录（含续记）。浮条据此决定显不显示。 */
    val recording: Boolean get() = session is TrackSessionState.Recording

    /** 正在记录的会话 id；不在记录时为 null。列表里没有这一行，它只用于“不许关掉实时线”。 */
    val recordingId: Long?
        get() = (session as? TrackSessionState.Recording)?.session?.id

    /** 已请求停止、正在收尾：按钮要立刻禁用，重复点会生成两次文件。 */
    val stopping: Boolean get() = session == TrackSessionState.Stopping
}

/**
 * 历史列表里的一行。
 *
 * 只放数字与已格式化的时间，单位文案留给 Compose 用 `track_unit_*` 拼：ViewModel 里写死
 * “km”“点”等于绕开 `strings.xml`，换语言时必然漏掉。[unfinished] 与 [gpxMissing] 是两种
 * 不同的“不完整”，列表里要分别标出来——前者还能续记，后者只能重试生成。
 *
 * 行内**不显示 GPX 文件大小**（2026-12-10 用户要求）：改为显示 [durationMillis] 对应的用时，
 * 文件多大对“这是哪次行程”没有帮助。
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

/** 预览地图要的一份几何：点、断点、每个点的速度色级（与主地图同一套色带）。 */
data class PreviewGeometry(
    val points: List<com.fshake.mapboard.domain.model.GeoPoint>,
    val breaks: List<Boolean>,
    val levels: List<Int>,
)
