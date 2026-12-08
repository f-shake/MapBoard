package com.fshake.mapboard.ui.track

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fshake.mapboard.R
import com.fshake.mapboard.domain.model.SpeedUnit
import com.fshake.mapboard.domain.model.TrackSessionState
import com.fshake.mapboard.domain.model.TrackStats
import com.fshake.mapboard.ui.components.MbIcon
import com.fshake.mapboard.ui.formatBytes
import com.fshake.mapboard.ui.UNKNOWN_VALUE
import com.fshake.mapboard.ui.coordinateText
import com.fshake.mapboard.ui.headingText
import com.fshake.mapboard.ui.resolve
import com.fshake.mapboard.ui.theme.MbControl
import com.fshake.mapboard.ui.theme.MbSpacing
import com.fshake.mapboard.ui.trackDistanceText
import com.fshake.mapboard.ui.trackDurationText
import com.fshake.mapboard.ui.trackPointsText
import com.fshake.mapboard.ui.trackSpeedText
import java.util.Locale
import kotlinx.coroutines.flow.filterNotNull

/**
 * 轨迹抽屉的内容。
 *
 * 与图层/底图/文件抽屉同一套语言：顶部一行标题 + 状态、正文用分隔线与行，不堆卡片；
 * 高度由宿主约束（`ModalBottomSheet` + `heightIn(max = …)`），这里只铺满宽度。
 *
 * **提示由本面板负责**：`state.message` 在这里喂给传入的 [snackbarHostState] 并调用
 * [onDismissMessage]，`SnackbarHost` 也由本面板画在内容底部——抽屉是独立 Dialog 窗口，
 * 宿主自己的 SnackbarHost 会被它整条盖住。宿主只在抽屉没打开时对同一条 message 另做一次
 * 消费（从通知栏停止、服务异常收尾这类提示发生时抽屉本来就是关着的），两边用
 * `showTrack` 互斥，所以不会同时出现两遍。
 *
 * 错误对话框只有宿主一处：抽屉里再弹一份，会和宿主那份叠在一起，而且抽屉那份没有
 * “去设置”，权限类错误弹出来也跳不了设置。
 *
 * [onBack] 用作“开始新记录但已有未结束会话”那个三选对话框的取消（对应
 * `TrackViewModel.dismissBlocked()`）；抽屉本身的关闭仍走宿主的 `onDismissRequest`。
 */
@Composable
fun TrackPanel(
    state: TrackUiState,
    snackbarHostState: SnackbarHostState,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onResume: () -> Unit,
    onFinishLeftover: () -> Unit,
    onHide: () -> Unit,
    onSelect: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onExport: (Long) -> Unit,
    onResumeTrack: (Long) -> Unit,
    onShare: (Long) -> Unit,
    onChart: (Long) -> Unit,
    onRetryGpx: (Long) -> Unit,
    onImportGpx: () -> Unit,
    onDismissMessage: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    /**
     * 正在记录的这条轨迹的“走着的”用时（毫秒）；null 表示面板显示的不是当前记录。
     *
     * 为什么不能直接用 `stats.durationMillis`：那是“最后一个落库点−会话开始”，一个点都
     * 没落库时恒为 0（用户 2026-12-08 反馈：记录五分钟，抽屉一直显示 00:00）。墙钟由宿主
     * 每秒钟算一次传进来，与地图气泡同一口径（见 `RecordClock`）。
     */
    recordDurationMillis: Long? = null,
) {
    var pendingDelete by remember { mutableStateOf<TrackRowUi?>(null) }
    // 一次性提示的消费。
    //
    // 三个约束凑在一起，只有这种写法同时满足：
    // 1. 先 dismiss 再 showSnackbar——`showSnackbar` 会挂起到用户看完（约 4 秒），这期间
    //    状态里的提示还在；用户若在这 4 秒内关掉抽屉，宿主那边的 `LaunchedEffect(message)`
    //    是首次进入组合、key 仍是那条非空提示，同一条消息会被再弹一遍。
    // 2. effect 的 key 必须是 `Unit`（不能是 `state.message`）——dismiss 之后 key 变成 null，
    //    装着 `showSnackbar` 的协程会被取消，`SnackbarHostState` 在取消路径里清掉
    //    `currentSnackbarData`，抽屉内的提示就只剩一帧。
    // 3. 所以要能读到最新状态而不重建协程：`rememberUpdatedState` + `snapshotFlow`。
    val currentState by rememberUpdatedState(state)
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        snapshotFlow { currentState.message }
            .filterNotNull()
            .collect { message ->
                onDismissMessage()
                snackbarHostState.showSnackbar(message.resolve(context))
            }
    }

    Box(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = MbSpacing.page)) {
            Header(state)
            when {
                state.recording -> RecordingSection(
                    state = state,
                    onStop = onStop,
                    recordDurationMillis = recordDurationMillis,
                )

                state.stopping -> StoppingSection(state = state)

                else -> IdleSection(
                    state = state,
                    onStart = onStart,
                    onHide = onHide,
                )
            }

            // 未结束会话的提示行只在没记录时出现：记录中那条就是当前会话，不需要“继续”
            if (!state.recording && !state.stopping) {
                state.leftover?.let { leftover ->
                    LeftoverRow(
                        leftover = leftover,
                        onResume = onResume,
                        onFinishLeftover = onFinishLeftover,
                        modifier = Modifier.padding(top = MbSpacing.sm),
                    )
                }
            }

            val range = state.legendRange
            if (range != null && state.legend.isNotEmpty()) {
                Legend(
                    colors = state.legend,
                    range = range,
                    speedUnit = state.speedUnit,
                    modifier = Modifier.padding(top = MbSpacing.md),
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = MbSpacing.md))
            TrackList(
                state = state,
                onSelect = onSelect,
                onExport = onExport,
                onResumeTrack = onResumeTrack,
                onShare = onShare,
                onChart = onChart,
                onRetryGpx = onRetryGpx,
                onImportGpx = onImportGpx,
                onDeleteRequest = { pendingDelete = it },
            )
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }

    pendingDelete?.let { row ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.track_action_delete)) },
            text = { Text(stringResource(R.string.track_delete_confirm, row.name)) },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    onDelete(row.id)
                }) {
                    Text(stringResource(R.string.action_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (state.pendingStartBlocked) {
        AlertDialog(
            onDismissRequest = onBack,
            title = { Text(stringResource(R.string.track_leftover_title)) },
            text = { Text(stringResource(R.string.track_new_session_blocked)) },
            confirmButton = {
                Row {
                    TextButton(onClick = onResume) {
                        Text(stringResource(R.string.track_action_resume))
                    }
                    TextButton(onClick = onFinishLeftover) {
                        Text(stringResource(R.string.track_action_finish_leftover))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = onBack) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun Header(state: TrackUiState) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = MbSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.track_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f),
        )
        StatusChip(state.session)
    }
}

/** 状态记号：一个圆点 + 两字状态，抽屉标题行与横幅共用同一个语义。 */
@Composable
private fun StatusChip(session: TrackSessionState) {
    val color = when (session) {
        TrackSessionState.Idle -> MaterialTheme.colorScheme.outline
        is TrackSessionState.Recording -> MaterialTheme.colorScheme.primary
        TrackSessionState.Stopping -> MaterialTheme.colorScheme.secondary
    }
    Row(
        modifier = Modifier
            .clip(MaterialTheme.shapes.extraSmall)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = MbSpacing.sm, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(
            modifier = Modifier
                .size(8.dp)
                .background(color = color, shape = CircleShape),
        )
        Spacer(modifier = Modifier.width(MbSpacing.xs))
        Text(
            text = stringResource(session.statusTextRes()),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RecordingSection(
    state: TrackUiState,
    onStop: () -> Unit,
    recordDurationMillis: Long?,
) {
    val stats = state.stats
    StatsGrid(
        stats = stats,
        gnss = state.gnss,
        barometer = state.barometer,
        speedUnit = state.speedUnit,
        fix = fixOf(state),
        durationOverride = recordDurationMillis,
    )
    if (stats == null || stats.pointCount == 0) {
        Text(
            text = stringResource(R.string.track_state_waiting),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = MbSpacing.xs),
        )
    }
    PrimaryButton(
        text = stringResource(R.string.track_action_stop),
        icon = Icons.Outlined.Stop,
        enabled = !state.busy,
        onClick = onStop,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = MbSpacing.sm),
    )
}

@Composable
private fun StoppingSection(state: TrackUiState) {
    StatsGrid(
        stats = state.stats,
        gnss = state.gnss,
        barometer = state.barometer,
        speedUnit = state.speedUnit,
        fix = fixOf(state),
    )
    // 收尾要落统计 + 写文件，按钮立刻禁用：重复点会生成两份文件
    PrimaryButton(
        text = stringResource(R.string.track_state_stopping),
        icon = null,
        enabled = false,
        onClick = {},
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = MbSpacing.md),
    )
}

@Composable
private fun IdleSection(state: TrackUiState, onStart: () -> Unit, onHide: () -> Unit) {
    PrimaryButton(
        text = stringResource(R.string.track_action_start),
        icon = Icons.Outlined.PlayArrow,
        enabled = !state.busy,
        onClick = onStart,
        modifier = Modifier.fillMaxWidth(),
    )
    // 统计网格挪走了（用户 2026-12-07 要求）：加载历史轨迹后，“开始记录”与“关闭全部轨迹”
    // 之间不该再压一整块数字——那些数详情页里有，抽屉只留操作；停止记录后同理，看数去详情页
    // 或多看列表里那一行。
    // 多条轨迹可以同时显示，所以这里是“关掉全部”而不是“隐藏这一条”
    if (state.visibleIds.isNotEmpty()) {
        SecondaryButton(
            text = stringResource(R.string.track_action_hide),
            icon = Icons.Outlined.VisibilityOff,
            enabled = !state.busy,
            onClick = onHide,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MbSpacing.sm),
        )
    }
}

/** 主操作：实心主色、44dp 高，图标可选。全宽只用于“开始/停止”这种唯一主路径。 */
@Composable
private fun PrimaryButton(
    text: String,
    icon: ImageVector?,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(MbControl.primaryHeight),
        shape = MaterialTheme.shapes.small,
        contentPadding = PaddingValues(horizontal = MbSpacing.lg),
    ) {
        if (icon != null) {
            MbIcon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(MbSpacing.sm))
        }
        Text(text = text, style = MaterialTheme.typography.labelLarge)
    }
}

/** 次操作：描边、40dp 高。用于“隐藏轨迹”这种可选的、不会造成状态改变的入口。 */
@Composable
private fun SecondaryButton(
    text: String,
    icon: ImageVector?,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(MbControl.secondaryHeight),
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        contentPadding = PaddingValues(horizontal = MbSpacing.lg),
    ) {
        if (icon != null) {
            MbIcon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(MbSpacing.sm))
        }
        Text(text = text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun LeftoverRow(
    leftover: TrackRowUi,
    onResume: () -> Unit,
    onFinishLeftover: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 用一块浅容器色把“需要你决定的事”从统计网格里分出来，而不是继续堆一段文字
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(modifier = Modifier.padding(MbSpacing.md)) {
            Text(
                text = stringResource(R.string.track_leftover_title),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = stringResource(
                    R.string.track_leftover_body,
                    leftover.name,
                    leftover.pointCount,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = MbSpacing.xs),
            )
            Row(modifier = Modifier.padding(top = MbSpacing.xs)) {
                TextButton(onClick = onResume) {
                    Text(stringResource(R.string.track_action_resume))
                }
                TextButton(onClick = onFinishLeftover) {
                    Text(stringResource(R.string.track_action_finish_leftover))
                }
            }
        }
    }
}

/**
 * 统计网格：一行两个。
 *
 * 标签小一号、数值 titleSmall。卫星与气压两格是“有条件才显示”的：没有 GPS 硬件就没有
 * 卫星，没有气压计就没有气压——画一个“—”出来等于让用户以为读数坏了。两项都没有时网格
 * 就只剩 9 格，不会留下空洞。
 *
 * 累计爬升去掉了（用户 2026-12-06 要求）：手机上没有配气压海拔时它只是 GPS 高程的累加，
 * 噪声比真实爬升还大。取而代之的是经纬度、海拔、方向——现场想知道的“我在哪、朝哪走”。
 * [fix] 是这三格的取值来源：记录中取实时采样，查看历史时取那条轨迹的最后一个点。
 */
@Composable
private fun StatsGrid(
    stats: TrackStats?,
    gnss: com.fshake.mapboard.domain.model.GnssSnapshot?,
    barometer: BarometerUi?,
    speedUnit: SpeedUnit,
    fix: TrackFixUi,
    durationOverride: Long? = null,
) {
    val value = stats ?: TrackStats.Empty
    val cells = buildList {
        add(
            stringResource(R.string.track_stat_duration) to
                trackDurationText(durationOverride ?: value.durationMillis),
        )
        add(stringResource(R.string.track_stat_distance) to distanceText(value.distanceMeters))
        add(stringResource(R.string.track_stat_points) to trackPointsText(value.pointCount).resolve())
        add(stringResource(R.string.track_stat_speed_now) to speedText(value.currentSpeedMps, speedUnit))
        add(stringResource(R.string.track_stat_speed_avg) to speedText(value.avgSpeedMps, speedUnit))
        add(stringResource(R.string.track_stat_speed_max) to speedText(value.maxSpeedMps, speedUnit))
        add(
            stringResource(R.string.track_stat_longitude) to
                (fix.longitude?.let { coordinateText(it) } ?: UNKNOWN_VALUE),
        )
        add(
            stringResource(R.string.track_stat_latitude) to
                (fix.latitude?.let { coordinateText(it) } ?: UNKNOWN_VALUE),
        )
        add(stringResource(R.string.track_stat_altitude) to (fix.altitudeMeters?.let { metersText(it) } ?: UNKNOWN_VALUE))
        add(stringResource(R.string.track_stat_heading) to headingText(fix.headingDegrees))
        add(stringResource(R.string.track_stat_accuracy) to accuracyText(value.lastAccuracyMeters))
        if (gnss != null) {
            add(
                stringResource(R.string.track_stat_gnss) to
                    stringResource(R.string.track_gnss_value, gnss.satellitesInFix, gnss.satellitesInView),
            )
        }
        if (barometer != null) {
            add(stringResource(R.string.track_stat_pressure) to hPaText(barometer.pressureHpa))
            add(stringResource(R.string.track_stat_pressure_delta) to signedMetersText(barometer.deltaMeters))
        }
    }
    Column(modifier = Modifier.fillMaxWidth().padding(top = MbSpacing.xs)) {
        cells.chunked(2).forEach { pair ->
            Row(modifier = Modifier.fillMaxWidth()) {
                StatCell(
                    label = pair[0].first,
                    value = pair[0].second,
                    modifier = Modifier.weight(1f),
                )
                val second = pair.getOrNull(1)
                if (second != null) {
                    StatCell(
                        label = second.first,
                        value = second.second,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    // 统计项是奇数时最后一行只有一格：补一个空占位，别让它拉满整行
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

/**
 * 三格经纬度/海拔/方向的取值。
 *
 * 优先“正在看的那条历史轨迹的最后一点”：面板上半部分的数字都是那条轨迹的，位置也跟着它走，
 * 否则用户会以为这条历史轨迹在跟着自己移动。没有历史轨迹时才是实时采样。
 */
internal fun fixOf(state: TrackUiState): TrackFixUi {
    state.selectedLastPoint?.let { point ->
        return TrackFixUi(
            latitude = point.latitude,
            longitude = point.longitude,
            altitudeMeters = point.altitudeMeters,
            // 库里不存方向（`TrackPoint` 没有这一列）：只有“正在记录的那条”能从实时采样
            // 里补上朝向，历史轨迹这一格只能是占位符
            headingDegrees = if (state.showsRecording) state.liveFix?.bearingDegrees else null,
        )
    }
    val sample = state.liveFix ?: return TrackFixUi(null, null, null, null)
    return TrackFixUi(
        latitude = sample.latitude,
        longitude = sample.longitude,
        altitudeMeters = sample.altitudeMeters,
        headingDegrees = sample.bearingDegrees,
    )
}

/** 位置三格的取值；成员为 null 表示那一格没有数据。 */
internal data class TrackFixUi(
    val latitude: Double?,
    val longitude: Double?,
    val altitudeMeters: Double?,
    val headingDegrees: Double?,
)

@Composable
private fun StatCell(label: String, value: String, modifier: Modifier = Modifier) {
    // 更紧凑（用户 2026-12-06 要求）：上下留白 4dp→2dp、数值 titleMedium→titleSmall。
    // 十几格数字挤在抽屉里，改前要滑两屏才能看到“开始记录”。
    Column(modifier = modifier.padding(vertical = 2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(text = value, style = MaterialTheme.typography.titleSmall)
    }
}

/**
 * 速度图例：一条连续渐变条 + 三刻度（两端与中点），不再摆“六个色块”。
 *
 * 色块阵列会让人以为速度只有六档；连续条表达“无级”，两端数字给出这一节的真实范围。
 */
@Composable
private fun Legend(
    colors: List<Int>,
    range: ClosedFloatingPointRange<Double>,
    speedUnit: SpeedUnit,
    modifier: Modifier = Modifier,
) {
    val min = range.start
    val max = range.endInclusive
    val mid = (min + max) / 2
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.track_legend_title),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = stringResource(
                    R.string.track_legend_range,
                    speedValueText(min, speedUnit),
                    speedValueText(max, speedUnit),
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MbSpacing.xs)
                .height(LEGEND_BAR_HEIGHT)
                .clip(MaterialTheme.shapes.extraSmall)
                .background(
                    Brush.horizontalGradient(colors.map { Color(it) }),
                ),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
        ) {
            Text(
                text = speedValueText(min, speedUnit),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = speedValueText(mid, speedUnit),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = speedValueText(max, speedUnit),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TrackList(
    state: TrackUiState,
    onSelect: (Long) -> Unit,
    onExport: (Long) -> Unit,
    onResumeTrack: (Long) -> Unit,
    onShare: (Long) -> Unit,
    onChart: (Long) -> Unit,
    onRetryGpx: (Long) -> Unit,
    onImportGpx: () -> Unit,
    onDeleteRequest: (TrackRowUi) -> Unit,
) {
    var menuRowId by remember { mutableStateOf<Long?>(null) }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.track_list_title),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            // 从系统文件管理器拿一条已有 GPX 进来，导入后就是一条普通的历史轨迹
            TextButton(onClick = onImportGpx, enabled = !state.busy) {
                Text(stringResource(R.string.track_action_import_gpx))
            }
        }
        if (state.sessions.isEmpty()) {
            Text(
                text = stringResource(R.string.track_list_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = MbSpacing.sm),
            )
            return@Column
        }
        // fill = false：抽屉高度由宿主决定，行少时列表只占自身高度，不把抽屉撑成空腔
        LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
            items(state.sessions, key = { it.id }) { row ->
                TrackRow(
                    row = row,
                    selected = row.id == state.selectedId,
                    menuOpen = menuRowId == row.id,
                    onSelect = { onSelect(row.id) },
                    onMenuOpen = { menuRowId = row.id },
                    onMenuDismiss = { menuRowId = null },
                    onExport = { onExport(row.id) },
                    onResumeTrack = { onResumeTrack(row.id) },
                    onShare = { onShare(row.id) },
                    onChart = { onChart(row.id) },
                    onRetryGpx = { onRetryGpx(row.id) },
                    onDelete = {
                        menuRowId = null
                        onDeleteRequest(row)
                    },
                )
            }
        }
    }
}

@Composable
private fun TrackRow(
    row: TrackRowUi,
    selected: Boolean,
    menuOpen: Boolean,
    onSelect: () -> Unit,
    onMenuOpen: () -> Unit,
    onMenuDismiss: () -> Unit,
    onExport: () -> Unit,
    onShare: () -> Unit,
    onChart: () -> Unit,
    onRetryGpx: () -> Unit,
    onResumeTrack: () -> Unit,
    onDelete: () -> Unit,
) {
    val moreActionsDescription = stringResource(R.string.track_action_more)
    val detail = buildList {
        add(row.startedText)
        add(trackPointsText(row.pointCount).resolve())
        add(distanceText(row.distanceMeters))
        row.gpxBytes?.let { add(formatBytes(it)) }
    }.joinToString(DETAIL_SEPARATOR)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect)
            .padding(vertical = MbSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = MbSpacing.sm),
        ) {
            Text(
                text = row.name,
                style = MaterialTheme.typography.bodyMedium,
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (row.unfinished || row.gpxMissing) {
                Row(
                    modifier = Modifier.padding(top = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(MbSpacing.xs),
                ) {
                    if (row.unfinished) {
                        Tag(
                            text = stringResource(R.string.track_list_unfinished),
                            // 用 secondary（浅绿）而不是 tertiary：本主题没定义 tertiary，
                            // 默认值会落到粉紫，和墨绿体系完全不是一套颜色
                            container = MaterialTheme.colorScheme.secondaryContainer,
                            content = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                    if (row.gpxMissing) {
                        Tag(
                            text = stringResource(R.string.track_list_gpx_missing),
                            container = MaterialTheme.colorScheme.errorContainer,
                            content = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }
        }
        // 触发按钮用图标，读屏要能说出“更多操作”
        Box {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .semantics { contentDescription = moreActionsDescription }
                    .clickable(onClick = onMenuOpen),
                contentAlignment = Alignment.Center,
            ) {
                MbIcon(
                    imageVector = Icons.Outlined.MoreVert,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = onMenuDismiss) {
                // 已停止的轨迹可以接着记（A6 的 D3）：同一条轨迹往下走，断点处不连线
                if (!row.unfinished) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.track_action_resume)) },
                        onClick = {
                            onMenuDismiss()
                            onResumeTrack()
                        },
                    )
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.track_action_export)) },
                    onClick = {
                        onMenuDismiss()
                        onExport()
                    },
                )
                // 分享与导出并列：导出是“存到自己挑的位置”，分享是“交给别的应用”，
                // 两件事不能互相替代（用户 2026-12-05 指出只有导出没有分享）
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.track_action_share)) },
                    onClick = {
                        onMenuDismiss()
                        onShare()
                    },
                )
                // 记录中的会话没有详情入口（用户 2026-12-07 裁决 Q1B）：它的点还在往库里写，
                // 页面上只能是半成品。停止之后这一项才出现。
                if (!row.unfinished) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.track_action_detail)) },
                        onClick = {
                            onMenuDismiss()
                            onChart()
                        },
                    )
                }
                // 只有“已结束但文件没生成”才需要重试，正常情况下这一项是噪音。
                // 少于两个点的会话是按 E4 刻意不生成文件的，重试一次也还是同一个结果，
                // 所以不给这个入口，免得用户反复点一个永远不成功的按钮。
                if (row.gpxMissing && row.pointCount >= MIN_POINTS_FOR_GPX) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.track_action_retry_gpx)) },
                        onClick = {
                            onMenuDismiss()
                            onRetryGpx()
                        },
                    )
                }
                // 记录中的那一行不给删除（§8）：软删会让“正在记录的会话被隐藏”这种矛盾状态出现。
                // 只靠 VM 里拦一句“正在记录，不能删除”会让用户以为菜单坏了，直接把项禁用掉。
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.track_action_delete)) },
                    onClick = onDelete,
                    enabled = !row.unfinished,
                )
            }
        }
    }
}

/** 小状态标签：圆角底色 + 小字，比纯彩色文字更像“标签”而不是“报错”。 */
@Composable
private fun Tag(text: String, container: Color, content: Color) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = content,
        modifier = Modifier
            .clip(MaterialTheme.shapes.extraSmall)
            .background(container)
            .padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

@StringRes
private fun TrackSessionState.statusTextRes(): Int = when (this) {
    TrackSessionState.Idle -> R.string.track_state_idle
    is TrackSessionState.Recording -> R.string.track_state_recording
    TrackSessionState.Stopping -> R.string.track_state_stopping
}

/** 距离口径与单位文案统一在 Formatters 里定义，这里只是给 Compose 里少写一层 resolve。 */
@Composable
private fun distanceText(meters: Double): String = trackDistanceText(meters).resolve()

@Composable
private fun speedText(mps: Double?, unit: SpeedUnit): String = trackSpeedText(mps, unit).resolve()

@Composable
private fun metersText(meters: Double): String =
    stringResource(R.string.track_unit_m, wholeNumber(meters))

@Composable
private fun accuracyText(meters: Float?): String =
    if (meters == null) {
        stringResource(R.string.track_unit_unknown)
    } else {
        stringResource(R.string.track_unit_m, wholeNumber(meters.toDouble()))
    }

@Composable
private fun speedValueText(kmh: Double, unit: SpeedUnit): String =
    if (unit == SpeedUnit.METERS_PER_SECOND) {
        stringResource(R.string.track_unit_mps, oneDecimal(kmh / 3.6))
    } else {
        stringResource(R.string.track_unit_kmh, oneDecimal(kmh))
    }

@Composable
private fun hPaText(hpa: Double): String = stringResource(R.string.track_unit_hpa, oneDecimal(hpa))

@Composable
private fun signedMetersText(meters: Double): String =
    stringResource(R.string.track_unit_m, signedOneDecimal(meters))

private fun wholeNumber(value: Double): String =
    String.format(Locale.US, "%.0f", value.coerceAtLeast(0.0))

private fun oneDecimal(value: Double): String = String.format(Locale.US, "%.1f", value)

private fun signedOneDecimal(value: Double): String = String.format(Locale.US, "%+.1f", value)

private const val DETAIL_SEPARATOR = " · "

/** 与会话定稿侧同一个门槛：少于两颗点不生成 GPX（E4），也就不提供“重试生成”。 */
private const val MIN_POINTS_FOR_GPX = 2

private val LEGEND_BAR_HEIGHT = 12.dp


