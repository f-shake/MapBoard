package com.fshake.mapboard.ui.crash

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.fshake.mapboard.R
import com.fshake.mapboard.logging.CrashReport
import com.fshake.mapboard.ui.theme.MbSpacing

/**
 * 上次运行的崩溃提示。
 *
 * 只读 [report] 的关键三行；“复制详情”把完整文本（含堆栈与日志尾巴）放进剪贴板，
 * 不关闭弹窗。没有上报、重启、忽略版本这些入口。
 */
@Composable
fun CrashReportDialog(
    report: CrashReport,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val clipboard = remember(context) {
        context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    }
    var copied by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.crash_dialog_title)) },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.crash_dialog_time, report.time),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = stringResource(
                        R.string.crash_dialog_exception,
                        report.exceptionType,
                        report.message,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = stringResource(R.string.crash_dialog_location, report.firstFrame),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (copied) {
                    Spacer(Modifier.height(MbSpacing.sm))
                    Text(
                        text = stringResource(R.string.crash_dialog_copied),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    clipboard?.setPrimaryClip(
                        ClipData.newPlainText(
                            resources.getString(R.string.crash_clip_label),
                            report.format(),
                        ),
                    )
                    copied = true
                },
            ) {
                Text(stringResource(R.string.action_copy_details))
            }
        },
    )
}
