package com.fshake.mapboard.ui.project

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.fshake.mapboard.R
import com.fshake.mapboard.domain.model.ImportStage
import com.fshake.mapboard.ui.formatBytes
import com.fshake.mapboard.ui.map.ImportUi
import com.fshake.mapboard.ui.theme.MbSpacing

/**
 * 没有工程时的空状态：一句说明 + 一个导入入口。
 *
 * 不做插画、不做卡片网格——这里只有一件事可做。
 */
@Composable
fun EmptyProject(
    onPickPackage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = MbSpacing.page),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(R.string.map_empty_title),
            style = MaterialTheme.typography.headlineSmall,
            // 显式给色：空状态是整个界面里唯一没有父级容器的位置，不能靠 LocalContentColor
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(R.string.map_empty_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = MbSpacing.sm),
        )
        TextButton(
            onClick = onPickPackage,
            modifier = Modifier.padding(top = MbSpacing.lg),
        ) {
            Text(stringResource(R.string.map_empty_action))
        }
    }
}

/**
 * 导入进度/失败对话框。
 *
 * 导入期间不可取消：解包与替换是原子的，中途退出只会留下一个待清理的临时目录，
 * 而且界面上也看不出“进行到哪一步”，不如让它跑完。
 */
@Composable
fun ImportDialog(
    import: ImportUi,
    onDismissError: () -> Unit,
) {
    when {
        import.running -> AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.map_import_running)) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = stageLabel(import.stage),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    val fraction = import.fraction
                    if (fraction == null) {
                        // 拿不到总量（SAF 的 uri 常见）：只表示“在动”，不假装百分比
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = MbSpacing.md),
                        )
                    } else {
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = MbSpacing.md),
                        )
                        Text(
                            text = stringResource(
                                R.string.map_import_progress_bytes,
                                formatBytes(import.doneBytes),
                                formatBytes(import.totalBytes),
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(top = MbSpacing.sm),
                        )
                    }
                }
            },
            confirmButton = {},
        )

        import.error != null -> AlertDialog(
            onDismissRequest = onDismissError,
            title = { Text(stringResource(R.string.map_import_failed)) },
            text = { Text(import.error) },
            confirmButton = {
                TextButton(onClick = onDismissError) {
                    Text(stringResource(R.string.action_confirm))
                }
            },
        )
    }
}

/** 阶段名。文案在组合里解析，ViewModel 只持有领域枚举。 */
@Composable
private fun stageLabel(stage: ImportStage?): String = when (stage) {
    ImportStage.COPYING -> stringResource(R.string.map_import_stage_copying)
    ImportStage.INSPECTING -> stringResource(R.string.map_import_stage_inspecting)
    ImportStage.EXTRACTING -> stringResource(R.string.map_import_stage_extracting)
    ImportStage.DECODING -> stringResource(R.string.map_import_stage_decoding)
    ImportStage.REPLACING -> stringResource(R.string.map_import_stage_replacing)
    ImportStage.LOADING -> stringResource(R.string.map_import_stage_loading)
    null -> ""
}

/** 原生文件选择器的 MIME 过滤：`.mbmpkg` 常被识别成 octet-stream 或 zip。 */
val PACKAGE_MIME_TYPES: Array<String> = arrayOf("application/octet-stream", "application/zip", "*/*")

/** 读取“最近”里的显示名；拿不到就返回 null 让导入侧按文件名兜底。 */
fun displayNameOf(context: android.content.Context, uri: android.net.Uri): String? {
    if (uri.scheme != "content") {
        return uri.lastPathSegment
    }
    return runCatching {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) cursor.getString(index) else null
                } else {
                    null
                }
            }
    }.getOrNull()
}
