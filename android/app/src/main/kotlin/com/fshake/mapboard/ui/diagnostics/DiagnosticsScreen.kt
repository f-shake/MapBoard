package com.fshake.mapboard.ui.diagnostics

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fshake.mapboard.BuildConfig
import com.fshake.mapboard.R
import com.fshake.mapboard.data.location.LocationBackend
import com.fshake.mapboard.ui.components.MbIcon
import com.fshake.mapboard.ui.theme.MbSpacing
import kotlinx.coroutines.launch

/**
 * 诊断页：版本、日志目录与大小、崩溃状态，以及仅 debug 的调试入口。
 *
 * 行高 40dp，标签用 onSurfaceVariant、值用 onSurface；整页可滚动，200% 字体放大不截断。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: DiagnosticsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val clipboard = remember(context) {
        context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    }
    var showClearLogsConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is DiagnosticsEvent.LogsCleared -> snackbarHostState.showSnackbar(
                    resources.getString(R.string.message_logs_cleared, event.count),
                )
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.diagnostics_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        MbIcon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(
                start = MbSpacing.page,
                end = MbSpacing.page,
                top = MbSpacing.sm,
                bottom = MbSpacing.section,
            ),
        ) {
            item { SectionHeader(R.string.diagnostics_section_app) }
            item { InfoRow(stringResource(R.string.diagnostics_version), state.versionName) }
            item { InfoRow(stringResource(R.string.diagnostics_version_code), state.versionCode.toString()) }
            item { InfoRow(stringResource(R.string.diagnostics_build_type), state.buildType) }
            item { InfoRow(stringResource(R.string.diagnostics_application_id), state.applicationId) }
            item { InfoRow(stringResource(R.string.diagnostics_esri_version), state.esriVersion) }

            item { SectionHeader(R.string.diagnostics_section_project) }
            item {
                InfoRow(
                    label = stringResource(R.string.diagnostics_project_name),
                    value = state.projectName ?: stringResource(R.string.diagnostics_empty_value),
                )
            }
            item {
                InfoRow(
                    label = stringResource(R.string.diagnostics_layers),
                    value = stringResource(
                        R.string.diagnostics_layers_value,
                        state.layerCount,
                        state.visibleCount,
                    ),
                )
            }
            item {
                InfoRow(
                    label = stringResource(R.string.diagnostics_unavailable),
                    value = state.unavailableCount.toString(),
                )
            }
            item {
                InfoRow(
                    label = stringResource(R.string.diagnostics_cache_size),
                    value = stringResource(
                        R.string.diagnostics_cache_value,
                        state.cacheFileCount,
                        state.cacheBytesText,
                    ),
                )
            }

            item { SectionHeader(R.string.diagnostics_section_files) }
            item {
                InfoRow(
                    label = stringResource(R.string.diagnostics_ftp_state),
                    value = when {
                        state.ftpAddress != null && state.ftpPort != null -> stringResource(
                            R.string.diagnostics_ftp_running,
                            "${state.ftpAddress}:${state.ftpPort}",
                        )

                        state.ftpRunning -> stringResource(R.string.files_state_running)
                        else -> stringResource(R.string.files_state_stopped)
                    },
                )
            }
            item {
                InfoRow(
                    label = stringResource(R.string.diagnostics_inbox),
                    value = stringResource(
                        R.string.diagnostics_inbox_value,
                        state.inboxFileCount,
                        state.inboxBytesText,
                    ),
                )
            }

            item { SectionHeader(R.string.diagnostics_section_track) }
            item {
                InfoRow(
                    label = stringResource(R.string.diagnostics_track_state),
                    value = if (state.trackRecording) {
                        stringResource(R.string.diagnostics_track_recording, state.trackName.orEmpty())
                    } else {
                        stringResource(R.string.diagnostics_track_idle)
                    },
                )
            }
            item {
                InfoRow(
                    label = stringResource(R.string.diagnostics_track_points),
                    value = state.trackPoints.toString(),
                )
            }
            item {
                InfoRow(
                    label = stringResource(R.string.diagnostics_track_last_fix),
                    value = state.trackLastFix ?: stringResource(R.string.diagnostics_empty_value),
                )
            }
            item {
                InfoRow(
                    label = stringResource(R.string.diagnostics_track_provider),
                    value = state.trackProvider ?: stringResource(R.string.diagnostics_empty_value),
                )
            }
            // 定位实现：与上面的“定位来源”不同——那是最近一颗采样的 provider（gps/network），
            // 这里回答“设置里那个开关现在会选哪条实现”，排查限流类问题时先看这一行
            item {
                InfoRow(
                    label = stringResource(R.string.diagnostics_location_backend),
                    value = when (state.locationBackend) {
                        LocationBackend.GOOGLE_FUSED ->
                            stringResource(R.string.diagnostics_location_backend_google_fused)
                        LocationBackend.LOCATION_MANAGER ->
                            stringResource(R.string.diagnostics_location_backend_manager)
                        LocationBackend.LOCATION_MANAGER_NO_GMS ->
                            stringResource(R.string.diagnostics_location_backend_manager_no_gms)
                    },
                )
            }
            item { InfoRow(stringResource(R.string.diagnostics_track_db_size), state.trackDbBytesText) }

            item { SectionHeader(R.string.diagnostics_section_logs) }
            item { InfoRow(stringResource(R.string.diagnostics_log_directory), state.logDirectory) }
            item {
                InfoRow(
                    label = stringResource(R.string.diagnostics_log_size),
                    value = when {
                        !state.logWritable -> stringResource(R.string.diagnostics_log_not_writable)
                        state.logSizeBytes == 0L -> "0 B"
                        else -> state.logSizeText
                    },
                )
            }
            item {
                ActionRow {
                    TextButton(
                        onClick = {
                            clipboard?.setPrimaryClip(
                                ClipData.newPlainText(
                                    resources.getString(R.string.diagnostics_log_path_clip_label),
                                    state.logDirectory,
                                ),
                            )
                            scope.launch {
                                snackbarHostState.showSnackbar(
                                    resources.getString(R.string.message_log_path_copied),
                                )
                            }
                        },
                    ) {
                        Text(stringResource(R.string.diagnostics_action_copy_log_path))
                    }
                    TextButton(onClick = { showClearLogsConfirm = true }) {
                        Text(stringResource(R.string.diagnostics_action_clear_logs))
                    }
                }
            }

            item { SectionHeader(R.string.diagnostics_section_crash) }
            item {
                InfoRow(
                    label = stringResource(R.string.diagnostics_pending_crash),
                    value = stringResource(R.string.diagnostics_pending_crash_count, state.pendingCrashCount),
                )
            }
            item {
                InfoRow(
                    label = stringResource(R.string.diagnostics_last_crash_time),
                    value = state.lastCrashTime ?: stringResource(R.string.diagnostics_empty_value),
                )
            }

            if (BuildConfig.DEBUG) {
                item { SectionHeader(R.string.diagnostics_section_debug) }
                item {
                    ActionRow {
                        TextButton(
                            onClick = {
                                throw IllegalStateException(
                                    resources.getString(R.string.debug_crash_message),
                                )
                            },
                        ) {
                            Text(stringResource(R.string.diagnostics_action_test_crash))
                        }
                    }
                }
            }
        }
    }

    if (showClearLogsConfirm) {
        AlertDialog(
            onDismissRequest = { showClearLogsConfirm = false },
            title = { Text(stringResource(R.string.diagnostics_clear_logs_title)) },
            text = { Text(stringResource(R.string.diagnostics_clear_logs_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearLogsConfirm = false
                        viewModel.clearLogs()
                    },
                ) {
                    Text(stringResource(R.string.action_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearLogsConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun SectionHeader(@StringRes titleRes: Int) {
    Column(modifier = Modifier.padding(top = MbSpacing.section, bottom = MbSpacing.xs)) {
        Text(
            text = stringResource(titleRes),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MbSpacing.md),
    ) {
        Text(
            text = label,
            modifier = Modifier.widthIn(min = 96.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
        )
    }
}

@Composable
private fun ActionRow(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = MbSpacing.xs),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MbSpacing.sm),
        ) {
            content()
        }
    }
}
