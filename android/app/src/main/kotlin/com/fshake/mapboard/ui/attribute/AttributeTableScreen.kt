package com.fshake.mapboard.ui.attribute

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.ui.platform.LocalContext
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fshake.mapboard.R
import com.fshake.mapboard.domain.model.AttributePage
import com.fshake.mapboard.ui.components.MbIcon
import com.fshake.mapboard.ui.theme.MbSpacing

/**
 * 只读属性表：固定表头 + 懒加载行 + 底部分页。
 *
 * 横向靠外层 `horizontalScroll`，纵向靠 `LazyColumn`，两者不同轴所以不冲突；
 * 行只在可见时组合，32 字段的图层也不会一次撑爆。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttributeTableScreen(
    onBack: () -> Unit,
    onLocate: (layerId: String, objectId: Long) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AttributeTableViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var pageSizeMenu by remember { mutableStateOf(false) }
    var showQuery by remember { mutableStateOf(false) }
    if (showQuery) {
        QuerySheet(
            fields = state.page?.fields.orEmpty(),
            initial = state.query,
            error = state.queryError,
            onApply = {
                viewModel.applyQuery(it)
                showQuery = false
            },
            onClear = {
                viewModel.clearQuery()
                showQuery = false
            },
            onDismiss = {
                viewModel.dismissQueryError()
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
                    context.startActivity(
                        Intent.createChooser(intent, shareLabel),
                    )
                }
            }
            viewModel.dismissMessage()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(state.title) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        MbIcon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                },
                actions = {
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
                                    viewModel.exportCsv()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.attr_export_geojson)) },
                                onClick = {
                                    showExport = false
                                    viewModel.exportGeoJson()
                                },
                            )
                        }
                    }
                    IconButton(onClick = { showQuery = true }) {
                        MbIcon(
                            imageVector = Icons.Outlined.FilterList,
                            contentDescription = stringResource(R.string.attr_filter),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            when {
                state.loading && state.page == null -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) { CircularProgressIndicator() }

                state.error != null -> Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(text = state.error.orEmpty(), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = viewModel::retry) {
                        Text(stringResource(R.string.attr_retry))
                    }
                }

                state.isEmpty -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.attr_empty),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }

                else -> state.page?.let { page ->
                    AttributeTableBody(
                        page = page,
                        onLocate = { objectId -> onLocate(state.layerId, objectId) },
                        modifier = Modifier.weight(1f),
                    )
                    Pager(
                        page = page,
                        pageSizeMenu = pageSizeMenu,
                        onPageSizeMenu = { pageSizeMenu = it },
                        onPageSize = viewModel::setPageSize,
                        onPrevious = viewModel::previousPage,
                        onNext = viewModel::nextPage,
                    )
                }
            }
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
    Box(modifier = modifier.fillMaxWidth().horizontalScroll(scroll)) {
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

@Composable
private fun Pager(
    page: AttributePage,
    pageSizeMenu: Boolean,
    onPageSizeMenu: (Boolean) -> Unit,
    onPageSize: (Int) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MbSpacing.sm, vertical = MbSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.attr_total, page.total),
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.weight(1f),
        )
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
        Box {
            TextButton(onClick = { onPageSizeMenu(true) }) {
                Text(stringResource(R.string.attr_page_size, page.pageSize))
            }
            DropdownMenu(expanded = pageSizeMenu, onDismissRequest = { onPageSizeMenu(false) }) {
                com.fshake.mapboard.domain.model.AttributePage.PAGE_SIZE_OPTIONS.forEach { size ->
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
}

private const val COLUMN_WIDTH_DP = 96
private const val LOCATE_WIDTH_DP = 64








