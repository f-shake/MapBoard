package com.fshake.mapboard.ui.track

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fshake.mapboard.R
import com.fshake.mapboard.domain.model.TrackSessionState
import com.fshake.mapboard.domain.model.TrackStats
import com.fshake.mapboard.domain.track.GpxFormat
import com.fshake.mapboard.ui.resolve
import com.fshake.mapboard.ui.theme.MbSpacing
import com.fshake.mapboard.ui.trackDistanceText
import kotlinx.coroutines.flow.filterNotNull
import com.fshake.mapboard.ui.trackPointsText
import com.fshake.mapboard.ui.trackSpeedText
import java.util.Locale

/**
 * 轨迹抽屉的内容。
 *
 * 与图层/底图/文件抽屉同一套语言：顶部一行标题 + 状态点、正文用分隔线与行，不堆卡片；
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
    onRetryGpx: (Long) -> Unit,
    onToggleFollow: (Boolean) -> Unit,
    onDismissMessage: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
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
                    onToggleFollow = onToggleFollow,
                )

                state.stopping -> StoppingSection(state = state, onStop = onStop)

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
                    )
                }
            }

            val range = state.legendRange
            if (range != null && state.legend.isNotEmpty()) {
                Legend(
                    colors = state.legend,
                    range = range,
                    modifier = Modifier.padding(top = MbSpacing.md),
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = MbSpacing.md))
            TrackList(
                state = state,
                onSelect = onSelect,
                onExport = onExport,
                onRetryGpx = onRetryGpx,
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

    // 错误对话框只有一个宿主（MapScreen）：抽屉里的那份会和宿主那份同时弹出，而且没有
    // “去设置”按钮，权限类错误从抽屉里弹出来就跳不了设置。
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
        Box(
            modifier = Modifier
                .size(STATUS_DOT_SIZE)
                .background(color = statusColor(state.session), shape = CircleShape),
        )
        Text(
            text = stringResource(state.session.statusTextRes()),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = MbSpacing.xs),
        )
    }
}

@Composable
private fun RecordingSection(
    state: TrackUiState,
    onStop: () -> Unit,
    onToggleFollow: (Boolean) -> Unit,
) {
    val stats = state.stats
    StatsGrid(stats = stats)
    if (stats == null || stats.pointCount == 0) {
        Text(
            text = stringResource(R.string.track_state_waiting),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = MbSpacing.xs),
        )
    }
    Button(
        onClick = onStop,
        enabled = !state.busy,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = MbSpacing.sm),
    ) {
        Text(stringResource(R.string.track_action_stop))
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = MbSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.track_follow),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = state.follow,
            onCheckedChange = onToggleFollow,
            enabled = !state.busy,
        )
    }
}

@Composable
private fun StoppingSection(state: TrackUiState, onStop: () -> Unit) {
    StatsGrid(stats = state.stats)
    // 收尾要落统计 + 写文件，按钮立刻禁用：重复点会生成两份文件
    Button(
        onClick = onStop,
        enabled = false,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = MbSpacing.sm),
    ) {
        Text(stringResource(R.string.track_state_stopping))
    }
}

@Composable
private fun IdleSection(state: TrackUiState, onStart: () -> Unit, onHide: () -> Unit) {
    Button(
        onClick = onStart,
        enabled = !state.busy,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(R.string.track_action_start))
    }
    // 停止之后保留最后一次统计与折线：这时面板既要有数字，也要有“隐藏轨迹”的入口
    val stats = state.stats
    if (stats != null && stats.pointCount > 0) {
        StatsGrid(stats = stats)
    }
    if (state.selectedId != null) {
        TextButton(
            onClick = onHide,
            enabled = !state.busy,
            modifier = Modifier.padding(top = MbSpacing.xs),
        ) {
            Text(stringResource(R.string.track_action_hide))
        }
    }
}

@Composable
private fun LeftoverRow(
    leftover: TrackRowUi,
    onResume: () -> Unit,
    onFinishLeftover: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = MbSpacing.sm),
    ) {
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

/** 统计网格：一行两个（窄屏也是两个，数值够短），标签小一号、数值用 titleMedium。 */
@Composable
private fun StatsGrid(stats: TrackStats?) {
    val value = stats ?: TrackStats.Empty
    val cells = listOf(
        stringResource(R.string.track_stat_duration) to GpxFormat.formatDuration(value.durationMillis),
        stringResource(R.string.track_stat_distance) to distanceText(value.distanceMeters),
        stringResource(R.string.track_stat_points) to trackPointsText(value.pointCount).resolve(),
        stringResource(R.string.track_stat_speed_now) to speedText(value.currentSpeedMps),
        stringResource(R.string.track_stat_speed_avg) to speedText(value.avgSpeedMps),
        stringResource(R.string.track_stat_speed_max) to speedText(value.maxSpeedMps),
        stringResource(R.string.track_stat_ascent) to metersText(value.ascentMeters),
        stringResource(R.string.track_stat_accuracy) to accuracyText(value.lastAccuracyMeters),
    )
    Column(modifier = Modifier.fillMaxWidth().padding(top = MbSpacing.sm)) {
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

@Composable
private fun StatCell(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier.padding(vertical = MbSpacing.xs)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(text = value, style = MaterialTheme.typography.titleMedium)
    }
}

/** 速度图例：6 个取样色块 + 本节速度分布的两端 km/h。 */
@Composable
private fun Legend(
    colors: List<Int>,
    range: ClosedFloatingPointRange<Double>,
    modifier: Modifier = Modifier,
) {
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
                    speedValueText(range.start),
                    speedValueText(range.endInclusive),
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MbSpacing.xs)
                .clip(MaterialTheme.shapes.small),
        ) {
            colors.forEach { argb ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(LEGEND_BAR_HEIGHT)
                        .background(Color(argb)),
                )
            }
        }
    }
}

@Composable
private fun TrackList(
    state: TrackUiState,
    onSelect: (Long) -> Unit,
    onExport: (Long) -> Unit,
    onRetryGpx: (Long) -> Unit,
    onDeleteRequest: (TrackRowUi) -> Unit,
) {
    var menuRowId by remember { mutableStateOf<Long?>(null) }
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.track_list_title),
            style = MaterialTheme.typography.titleSmall,
        )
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
    onRetryGpx: () -> Unit,
    onDelete: () -> Unit,
) {
    val moreActionsDescription = stringResource(R.string.track_action_more)
    val detail = listOf(
        row.startedText,
        trackPointsText(row.pointCount).resolve(),
        distanceText(row.distanceMeters),
    ).joinToString(DETAIL_SEPARATOR)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect)
            .padding(vertical = 2.dp),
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
                Row(modifier = Modifier.padding(top = 1.dp)) {
                    if (row.unfinished) {
                        Tag(
                            text = stringResource(R.string.track_list_unfinished),
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                    if (row.unfinished && row.gpxMissing) {
                        Text(
                            text = TAG_SEPARATOR,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (row.gpxMissing) {
                        Tag(
                            text = stringResource(R.string.track_list_gpx_missing),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
        // 触发按钮用符号，但读屏要能说出“更多操作”
        Box {
            TextButton(
                onClick = onMenuOpen,
                modifier = Modifier.semantics {
                    contentDescription = moreActionsDescription
                },
            ) {
                Text(text = MORE_SYMBOL, style = MaterialTheme.typography.titleMedium)
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = onMenuDismiss) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.track_action_export)) },
                    onClick = {
                        onMenuDismiss()
                        onExport()
                    },
                )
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

@Composable
private fun Tag(text: String, color: Color) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = color,
    )
}

@Composable
private fun statusColor(session: TrackSessionState): Color = when (session) {
    TrackSessionState.Idle -> MaterialTheme.colorScheme.outline
    is TrackSessionState.Recording -> MaterialTheme.colorScheme.primary
    TrackSessionState.Stopping -> MaterialTheme.colorScheme.secondary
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
private fun speedText(mps: Double?): String = trackSpeedText(mps).resolve()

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
private fun speedValueText(kmh: Double): String =
    stringResource(R.string.track_unit_kmh, oneDecimal(kmh))

private fun wholeNumber(value: Double): String =
    String.format(Locale.US, "%.0f", value.coerceAtLeast(0.0))

private fun oneDecimal(value: Double): String = String.format(Locale.US, "%.1f", value)

private const val DETAIL_SEPARATOR = " · "
private const val TAG_SEPARATOR = " · "
private const val MORE_SYMBOL = "⋯"

/** 与会话定稿侧同一个门槛：少于两颗点不生成 GPX（E4），也就不提供“重试生成”。 */
private const val MIN_POINTS_FOR_GPX = 2

private val STATUS_DOT_SIZE = 8.dp
private val LEGEND_BAR_HEIGHT = 8.dp
