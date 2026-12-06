package com.fshake.mapboard.ui.files

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fshake.mapboard.R
import com.fshake.mapboard.domain.model.FtpServerState
import com.fshake.mapboard.domain.repo.FtpDirectory
import com.fshake.mapboard.ui.formatBytes
import com.fshake.mapboard.ui.theme.MbSpacing

/**
 * 文件通道面板（底部抽屉的内容）。
 *
 * 宿主负责三件事，面板自己不碰：抽屉容器（`ModalBottomSheet` 之类）、系统栏内边距与
 * 背景圆角、以及一次性提示的展示（`state.message` 由宿主的 Snackbar 显示，
 * 面板本身不出 Snackbar，也不持有“提示已显示完”的回调）。
 *
 * 导入也由宿主接线（见 [onImport]）：它会替换整个工程，只能交给地图页统一处理。
 */
@Composable
fun FilesPanel(
    state: FilesUiState,
    onStartFtp: () -> Unit,
    onStopFtp: () -> Unit,
    onSelectDirectory: (FtpDirectory) -> Unit,
    onRefresh: () -> Unit,
    onPickExternal: () -> Unit,
    onImport: (String) -> Unit,
    onDelete: (String) -> Unit,
    onDismissError: () -> Unit,
    onCancelDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
    onExportPackage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 高度由宿主约束：这里只占满宽度，绝不 fillMaxSize / 不写死高度
    Column(modifier = modifier.fillMaxWidth().padding(horizontal = MbSpacing.page)) {
        Header(state)
        TextButton(onClick = onExportPackage, modifier = Modifier.padding(top = MbSpacing.xs)) {
            Text(stringResource(R.string.files_export_package))
        }
        if (state.notificationDenied) {
            // 常驻一行而不是靠 Snackbar：用户再打开面板时仍要知道“没有通知栏停止按钮”
            Text(
                text = stringResource(R.string.files_notification_denied_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = MbSpacing.sm),
            )
        }
        FtpSection(
            state = state,
            onStartFtp = onStartFtp,
            onStopFtp = onStopFtp,
            onSelectDirectory = onSelectDirectory,
        )
        HorizontalDivider(modifier = Modifier.padding(vertical = MbSpacing.md))
        // 两条进来的路并列摆：一边是“从系统里挑一个本机文件”，一边是“电脑通过 FTP 传上来”。
        // 用户不知道 FTP 面板在哪（原来它藏在另一颗“文件”按钮后面），所以这里连标题都不省
        OutlinedButton(
            onClick = onPickExternal,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.files_action_pick_external))
        }
        HorizontalDivider(modifier = Modifier.padding(vertical = MbSpacing.md))
        InboxSection(
            state = state,
            onRefresh = onRefresh,
            onImport = onImport,
            onDelete = onDelete,
        )
    }

    state.deleteTarget?.let { name ->
        AlertDialog(
            onDismissRequest = onCancelDelete,
            title = { Text(stringResource(R.string.files_action_delete)) },
            text = { Text(stringResource(R.string.files_delete_confirm, name)) },
            confirmButton = {
                TextButton(onClick = onConfirmDelete) {
                    Text(stringResource(R.string.action_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = onCancelDelete) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    state.error?.let { error ->
        AlertDialog(
            onDismissRequest = onDismissError,
            title = { Text(stringResource(R.string.files_state_failed)) },
            text = { Text(error.userMessage()) },
            confirmButton = {
                TextButton(onClick = onDismissError) {
                    Text(stringResource(R.string.action_confirm))
                }
            },
        )
    }
}

@Composable
private fun Header(state: FilesUiState) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = MbSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.files_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f),
        )
        StatusDot(state.ftp)
        Text(
            text = stringResource(state.ftp.statusTextRes()),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = MbSpacing.xs),
        )
    }
}

/** 8dp 状态点：运行绿（主题主色）、停止灰、失败红，启动中用过度的次要色。 */
@Composable
private fun StatusDot(ftp: FtpServerState) {
    val color: Color = when (ftp) {
        FtpServerState.Stopped -> MaterialTheme.colorScheme.outline
        FtpServerState.Starting -> MaterialTheme.colorScheme.secondary
        is FtpServerState.Running -> MaterialTheme.colorScheme.primary
        is FtpServerState.Failed -> MaterialTheme.colorScheme.error
    }
    Box(
        modifier = Modifier
            .size(STATUS_DOT_SIZE)
            .background(color = color, shape = CircleShape),
    )
}

@Composable
private fun FtpSection(
    state: FilesUiState,
    onStartFtp: () -> Unit,
    onStopFtp: () -> Unit,
    onSelectDirectory: (FtpDirectory) -> Unit,
) {
    val running = state.ftp as? FtpServerState.Running
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(MbSpacing.xs),
    ) {
        // 状态文字只在标题行出现一次；这里直接是地址/说明，避免同一个词上下重复
        if (running != null) {
            Text(
                text = stringResource(R.string.files_address_label),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (state.addresses.isEmpty()) {
                Text(
                    text = stringResource(R.string.files_no_address),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            } else {
                // 地址要照着敲进电脑，等宽字体与字距能让 0/O、1/l 分开
                state.addresses.forEach { address ->
                    Text(
                        text = address,
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = ADDRESS_LETTER_SPACING,
                    )
                }
            }
        } else if (state.ftp == FtpServerState.Stopped) {
            Text(
                text = stringResource(R.string.files_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // 对外暴露哪个目录：一行显示当前值，点开再选。原版是六个单选平铺，占掉半屏、
        // 和抽屉里其它控件也不搭；运行中不给换（换目录只对下一次启动生效）
        var dirMenuOpen by remember { mutableStateOf(false) }
        val currentDirLabel = FTP_DIRECTORY_LABELS
            .first { it.first == state.ftpDirectory }
            .second
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = running == null) { dirMenuOpen = true }
                .padding(vertical = MbSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.files_ftp_dir_title),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Box {
                Text(
                    text = stringResource(currentDirLabel),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (running == null) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                DropdownMenu(
                    expanded = dirMenuOpen,
                    onDismissRequest = { dirMenuOpen = false },
                ) {
                    FTP_DIRECTORY_LABELS.forEach { (directory, labelRes) ->
                        DropdownMenuItem(
                            text = { Text(stringResource(labelRes)) },
                            onClick = {
                                dirMenuOpen = false
                                onSelectDirectory(directory)
                            },
                        )
                    }
                }
            }
        }

        // 启动中或正在开关时才禁用：连点两次会让前台服务收到两次 start，
        // 而按钮文案跟着状态走，用户知道是等一下而不是坏了。
        // 停止中（还显示 Running）不能写“正在启动”，那是另一件事。
        val stopping = state.busy && running != null
        val disabled = state.ftp is FtpServerState.Starting || state.busy
        val labelRes = when {
            stopping -> R.string.files_state_stopping
            disabled -> R.string.files_state_starting
            running != null -> R.string.files_action_stop
            else -> R.string.files_action_open
        }
        Button(
            onClick = if (running != null) onStopFtp else onStartFtp,
            enabled = !disabled,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MbSpacing.xs),
        ) {
            Text(stringResource(labelRes))
        }
    }
}

@Composable
private fun InboxSection(
    state: FilesUiState,
    onRefresh: () -> Unit,
    onImport: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.files_inbox_title),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            if (state.files.isNotEmpty()) {
                Text(
                    text = stringResource(
                        R.string.files_inbox_summary,
                        state.files.size,
                        formatBytes(state.files.sumOf { it.sizeBytes }),
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onRefresh, enabled = !state.filesLoading) {
                Text(stringResource(R.string.files_action_refresh))
            }
        }

        if (state.files.isEmpty()) {
            // 载入中先不喊“收件箱是空的”：那会让用户以为刚上传的文件丢了
            if (!state.filesLoading) {
                Text(
                    text = stringResource(R.string.files_inbox_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = MbSpacing.sm),
                )
                // 第二行要把地址填进去才有意义；没有地址（服务没开、没连 Wi-Fi）时
                // 只说“空”，不硬编“设备地址”之类的占位词
                state.addresses.firstOrNull()?.let { address ->
                    Text(
                        text = stringResource(R.string.files_inbox_empty_hint, address),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            return@Column
        }

        // fill = false 的由来：抽屉高度由宿主决定，列表内容少于可用高度时只占自身高度，
        // 空列表不会把抽屉撑成一个空腔；内容更多时取走剩余高度并自己滚动。
        LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
            items(state.files, key = { it.name }) { file ->
                InboxRow(
                    file = file,
                    onImport = { onImport(file.name) },
                    onDelete = { onDelete(file.name) },
                )
            }
        }
    }
}

@Composable
private fun InboxRow(
    file: InboxRowUi,
    onImport: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = MbSpacing.sm),
        ) {
            Text(
                text = file.name,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = rowDetail(file),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // 只有地图包能导入；别的文件留着让人看得见、删得掉，但不给入口
        if (file.isPackage) {
            TextButton(onClick = onImport) {
                Text(stringResource(R.string.files_action_import))
            }
        }
        TextButton(onClick = onDelete) {
            Text(stringResource(R.string.files_action_delete))
        }
    }
}

/** 行内第二行：“2.4 MiB · 12-05 10:12”，非地图包再补一项类型说明。 */
@Composable
private fun rowDetail(file: InboxRowUi): String {
    val kind = if (file.isPackage) "" else stringResource(R.string.files_kind_other)
    return listOf(file.sizeText, file.timeText, kind)
        .filter { it.isNotEmpty() }
        .joinToString(DETAIL_SEPARATOR)
}

@StringRes
private fun FtpServerState.statusTextRes(): Int = when (this) {
    FtpServerState.Stopped -> R.string.files_state_stopped
    FtpServerState.Starting -> R.string.files_state_starting
    is FtpServerState.Running -> R.string.files_state_running
    is FtpServerState.Failed -> R.string.files_state_failed
}

/** 元信息各段之间的分隔符；单独拿出来，避免在 `Text` 里出现裸字面量。 */
private const val DETAIL_SEPARATOR = " · "

private val STATUS_DOT_SIZE = 8.dp

private val ADDRESS_LETTER_SPACING = 0.5.sp

/** 六个对外目录与它们的文案，顺序照原版 `FtpView.xaml` 的单选组。 */
private val FTP_DIRECTORY_LABELS = listOf(
    FtpDirectory.MAP_PACKAGE to R.string.files_ftp_dir_package,
    FtpDirectory.MAP_DATA to R.string.files_ftp_dir_data,
    FtpDirectory.TRACKS to R.string.files_ftp_dir_tracks,
    FtpDirectory.LOGS to R.string.files_ftp_dir_logs,
    FtpDirectory.APP_DATA to R.string.files_ftp_dir_app_data,
    FtpDirectory.APP_CACHE to R.string.files_ftp_dir_app_cache,
)

