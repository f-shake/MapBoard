package com.fshake.mapboard.ui.diagnostics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fshake.mapboard.BuildInfo
import com.fshake.mapboard.data.AppFiles
import com.fshake.mapboard.domain.AppDispatchers
import com.fshake.mapboard.logging.CrashReportStore
import com.fshake.mapboard.logging.FileLogTree
import com.fshake.mapboard.logging.LogFiles
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 诊断页的展示状态，全部是可直接渲染的字符串/数值。 */
data class DiagnosticsUiState(
    val versionName: String = "",
    val versionCode: Int = 0,
    val buildType: String = "",
    val applicationId: String = "",
    val logDirectory: String = "",
    val logSizeBytes: Long = 0L,
    val logSizeText: String = "",
    val logWritable: Boolean = true,
    val pendingCrashCount: Int = 0,
    val lastCrashTime: String? = null,
)

/** 一次性提示，交给界面转成 Snackbar（ViewModel 不持有 Context）。 */
sealed interface DiagnosticsEvent {
    /** 日志已清空，[count] 是实际删除的文件数。 */
    data class LogsCleared(val count: Int) : DiagnosticsEvent
}

/**
 * 诊断页状态：只读构建信息、目录、日志与崩溃文件。
 *
 * 文件操作走 IO 调度器，状态用 StateFlow 推给界面；每次进入页面调一次 [refresh]。
 */
@HiltViewModel
class DiagnosticsViewModel @Inject constructor(
    private val buildInfo: BuildInfo,
    private val appFiles: AppFiles,
    private val logFiles: LogFiles,
    private val fileLogTree: FileLogTree,
    private val crashReportStore: CrashReportStore,
    private val dispatchers: AppDispatchers,
) : ViewModel() {

    private val _state = MutableStateFlow(
        DiagnosticsUiState(
            versionName = buildInfo.versionName,
            versionCode = buildInfo.versionCode,
            buildType = buildInfo.buildType,
            applicationId = buildInfo.applicationId,
            logDirectory = appFiles.logs.absolutePath,
        ),
    )
    val state: StateFlow<DiagnosticsUiState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<DiagnosticsEvent>(extraBufferCapacity = 1)
    val events: SharedFlow<DiagnosticsEvent> = _events.asSharedFlow()

    init {
        refresh()
    }

    /** 重新读取日志大小与崩溃状态。 */
    fun refresh() {
        viewModelScope.launch {
            _state.value = withContext(dispatchers.io) {
                val size = logFiles.totalSize()
                DiagnosticsUiState(
                    versionName = buildInfo.versionName,
                    versionCode = buildInfo.versionCode,
                    buildType = buildInfo.buildType,
                    applicationId = buildInfo.applicationId,
                    logDirectory = appFiles.logs.absolutePath,
                    logSizeBytes = size,
                    logSizeText = formatBytes(size),
                    logWritable = !fileLogTree.isDisabled && logFiles.isWritable(),
                    pendingCrashCount = if (crashReportStore.hasPending()) 1 else 0,
                    lastCrashTime = crashReportStore.lastShown()?.time,
                )
            }
        }
    }

    /** 清空日志并刷新大小。 */
    fun clearLogs() {
        viewModelScope.launch {
            val removed = withContext(dispatchers.io) { logFiles.clear() }
            _events.tryEmit(DiagnosticsEvent.LogsCleared(removed))
            refresh()
        }
    }

    companion object {
        /** 人类可读的大小：0 B / 12.3 KiB / 4.5 MiB。 */
        fun formatBytes(bytes: Long): String = when {
            bytes < 0L -> "—"
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KiB", bytes / 1024.0)
            else -> String.format(Locale.US, "%.1f MiB", bytes / (1024.0 * 1024.0))
        }
    }
}
