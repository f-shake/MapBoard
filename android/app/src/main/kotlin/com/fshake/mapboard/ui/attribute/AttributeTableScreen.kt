package com.fshake.mapboard.ui.attribute

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.fshake.mapboard.R
import com.fshake.mapboard.domain.model.AttributePage
import com.fshake.mapboard.domain.query.QueryWhereBuilder
import com.fshake.mapboard.ui.components.MbIcon
import com.fshake.mapboard.ui.theme.MbSpacing

/**
 * 只读属性表抽屉。
 *
 * 固定表头 + 懒加载行 + 底部分页。横向靠外层 `horizontalScroll`，纵向靠 `LazyColumn`，
 * 两者不同轴所以不冲突；行只在可见时组合，32 字段的图层也不会一次撑爆。
 *
 * 为什么是抽屉而不是独立页面（A7 的 D12）：属性表点「定位」要回到地图，独立页面一 pop
 * 就把筛选条件与页码全丢了；做成抽屉后状态留在 `AttributeTableViewModel` 里，
 * 选中卡片上再点「属性表」就回到原来那份结果。
 */
@Composable
fun AttributeTablePanel(
    state: AttributeTableUiState,
    onClose: () -> Unit,
    onLocate: (objectId: Long) -> Unit,
    onApplyQuery: (com.fshake.mapboard.domain.query.FeatureQuery) -> Unit,
    onClearQuery: () -> Unit,
    onDismissQueryError: () -> Unit,
    onPageSize: (Int) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onRetry: () -> Unit,
    onExportCsv: () -> Unit,
    onExportGeoJson: () -> Unit,
    onDismissMessage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var pageSizeMenu by remember { mutableStateOf(false) }
    var showQuery by remember { mutableStateOf(false) }
    if (showQuery) {
        QuerySheet(
            fields = state.page?.fields.orEmpty(),
            initial = state.query,
            error = state.queryError,
            onApply = {
                onApplyQuery(it)
                // 只有真的生成了 where 子句才收抽屉：条件非法时 `applyQuery` 只写 queryError、
                // 不重载，抽屉一关红字就没人看得见了（与地图页那条查询同一口径）
                if (QueryWhereBuilder.build(it) is QueryWhereBuilder.Result.Built) {
                    showQuery = false
                }
            },
            onClear = {
                onClearQuery()
                showQuery = false
            },
            onDismiss = {
                onDismissQueryError()
                showQuery = false
            },
        )
    }

    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    // 文案在组合里取好：lint 不允许在回调里用 LocalContext 查资源
    val shareLabel = stringResource(R.string.attr_export_share)
    val messageText = state.message
    val sharePath = state.lastExportPath
    LaunchedEffect(messageText) {
        if (messageText != null) {
            // 导出落在应用私有目录，文件管理器看不见；给一个分享入口，文件才拿得出去
            val result = if (sharePath != null) {
                snackbar.showSnackbar(
                    message = messageText,
                    actionLabel = shareLabel,
                    duration = SnackbarDuration.Long,
                )
            } else {
                snackbar.showSnackbar(messageText, duration = SnackbarDuration.Long)
                SnackbarResult.Dismissed
            }
            if (result == SnackbarResult.ActionPerformed && sharePath != null) {
                runCatching {
                    val uri = FileProvider.getUriForFile(
                        context,
                        context.packageName + ".fileprovider",
                        java.io.File(sharePath),
                    )
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "application/octet-stream"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(intent, shareLabel))
                }
            }
            onDismissMessage()
        }
    }

    Box(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Header(
                state = state,
                onClose = onClose,
                onExportCsv = onExportCsv,
                onExportGeoJson = onExportGeoJson,
                onFilter = { showQuery = true },
            )
            when {
                state.loading && state.page == null -> Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = MbSpacing.lg),
                    contentAlignment = Alignment.Center,
                ) { CircularProgressIndicator() }

                state.error != null -> Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = MbSpacing.lg),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(text = state.error.orEmpty(), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = onRetry) {
                        Text(stringResource(R.string.attr_retry))
                    }
                }

                state.isEmpty -> Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = MbSpacing.lg),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (state.filtering) {
                            stringResource(R.string.query_result_empty)
                        } else {
                            stringResource(R.string.attr_empty)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }

                else -> state.page?.let { page ->
                    AttributeTableBody(
                        page = page,
                        onLocate = onLocate,
                        modifier = Modifier.weight(1f),
                    )
                    Pager(
                        page = page,
                        pageSizeMenu = pageSizeMenu,
                        onPageSizeMenu = { pageSizeMenu = it },
                        onPageSize = onPageSize,
                        onPrevious = onPrevious,
                        onNext = onNext,
                    )
                }
            }
        }
        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

@Composable
private fun Header(
    state: AttributeTableUiState,
    onClose: () -> Unit,
    onExportCsv: () -> Unit,
    onExportGeoJson: () -> Unit,
    onFilter: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = MbSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            // 有筛选时标题换成“查询结果 · 共 N 条”：从查询要素进来的用户一眼能看出这是查询结果，
            // 而不是“某个图层的全量属性表”
            text = if (state.filtering) {
                stringResource(R.string.query_result_count, state.page?.total ?: 0L)
            } else {
                state.title
            },
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = MbSpacing.sm),
        )
        Box {
            var showExport by remember { mutableStateOf(false) }
            IconButton(onClick = { showExport = true }) {
                MbIcon(
                    imageVector = Icons.Outlined.FileDownload,
                    contentDescription = stringResource(R.string.attr_export),
                )
            }
            DropdownMenu(expanded = showExport, onDismissRequest = { showExport = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.attr_export_csv)) },
                    onClick = {
                        showExport = false
                        onExportCsv()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.attr_export_geojson)) },
                    onClick = {
                        showExport = false
                        onExportGeoJson()
                    },
                )
            }
        }
        IconButton(onClick = onFilter) {
            MbIcon(
                imageVector = Icons.Outlined.FilterList,
                contentDescription = stringResource(R.string.attr_filter),
            )
        }
        IconButton(onClick = onClose) {
            MbIcon(
                imageVector = Icons.Outlined.Close,
                contentDescription = stringResource(R.string.action_close),
            )
        }
    }
}

@Composable
private fun AttributeTableBody(
    page: AttributePage,
    onLocate: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scroll = rememberScrollState()
    val totalWidth = (page.fields.size * COLUMN_WIDTH_DP + LOCATE_WIDTH_DP).dp
    Box(modifier = modifier.horizontalScroll(scroll)) {
        Column(modifier = Modifier.width(totalWidth).fillMaxHeight()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(vertical = MbSpacing.sm),
            ) {
                page.fields.forEach { field -> HeaderCell(field.displayName) }
                HeaderCell(stringResource(R.string.attr_locate), width = LOCATE_WIDTH_DP)
            }
            HorizontalDivider()
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(page.rows, key = { it.objectId }) { row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = MbSpacing.xs),
                    ) {
                        page.fields.forEachIndexed { index, _ ->
                            Text(
                                text = row.values.getOrElse(index) { "" },
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .width(COLUMN_WIDTH_DP.dp)
                                    .padding(horizontal = MbSpacing.sm),
                            )
                        }
                        TextButton(
                            onClick = { onLocate(row.objectId) },
                            modifier = Modifier.width(LOCATE_WIDTH_DP.dp),
                        ) {
                            Text(stringResource(R.string.attr_locate), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun HeaderCell(text: String, width: Int = COLUMN_WIDTH_DP) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .width(width.dp)
            .padding(horizontal = MbSpacing.sm),
    )
}

/**
 * 翻页栏：**两行**，不是一行。
 *
 * 原来「共 N 条 · 上一页 · 第 x/y 页 · 下一页 · 每页 n 条」挤在一行里，左侧那格用
 * `weight(1f)` 抢宽度；窄屏（小米6 360dp）叠加系统大字号时，四个按钮吃掉全部宽度，
 * 权重格被压成 0——「共 37 条」就糊成一坨竖线（用户 2026-12-06 报的就是这个）。
 * 现在改成上下两行，每行都允许换行，任何字号下都不会互相挤。
 */
@Composable
private fun Pager(
    page: AttributePage,
    pageSizeMenu: Boolean,
    onPageSizeMenu: (Boolean) -> Unit,
    onPageSize: (Int) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MbSpacing.sm, vertical = MbSpacing.xs),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.attr_total, page.total),
                style = MaterialTheme.typography.labelSmall,
            )
            Box {
                TextButton(onClick = { onPageSizeMenu(true) }) {
                    Text(stringResource(R.string.attr_page_size, page.pageSize))
                }
                DropdownMenu(expanded = pageSizeMenu, onDismissRequest = { onPageSizeMenu(false) }) {
                    AttributePage.PAGE_SIZE_OPTIONS.forEach { size ->
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.attr_page_size, size)) },
                            onClick = {
                                onPageSizeMenu(false)
                                onPageSize(size)
                            },
                        )
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            TextButton(onClick = onPrevious, enabled = page.hasPrevious) {
                Text(stringResource(R.string.attr_prev))
            }
            Text(
                text = stringResource(R.string.attr_page_info, page.pageIndex + 1, page.pageCount.coerceAtLeast(1)),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = MbSpacing.sm),
            )
            TextButton(onClick = onNext, enabled = page.hasNext) {
                Text(stringResource(R.string.attr_next))
            }
        }
    }
}

private const val COLUMN_WIDTH_DP = 96
private const val LOCATE_WIDTH_DP = 64
