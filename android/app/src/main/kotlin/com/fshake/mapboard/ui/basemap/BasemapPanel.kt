package com.fshake.mapboard.ui.basemap

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fshake.mapboard.R
import com.fshake.mapboard.domain.model.BasemapSource
import com.fshake.mapboard.ui.theme.MbSpacing
import kotlinx.coroutines.launch

/**
 * 底图面板：内置 1 条（只读）+ 自定义源（可删）、缓存开关与清空。
 */
@Composable
fun BasemapPanel(
    state: BasemapUiState,
    onSelect: (BasemapSource) -> Unit,
    onAdd: suspend (String, String) -> Boolean,
    onDelete: (String) -> Unit,
    onCacheEnabled: (Boolean) -> Unit,
    onClearCache: () -> Unit,
    onDismissAddError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<BasemapSource?>(null) }
    val scope = rememberCoroutineScope()
    var adding by remember { mutableStateOf(false) }

    Column(modifier = modifier.padding(horizontal = MbSpacing.page)) {
        Text(
            text = stringResource(R.string.basemap_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(vertical = MbSpacing.sm),
        )
        LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
            items(state.sources, key = { it.id }) { source ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = source.id == state.selectedId,
                        onClick = { onSelect(source) },
                    )
                    Text(
                        text = source.name,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = MbSpacing.sm),
                    )
                    if (!source.isBuiltin) {
                        TextButton(onClick = { pendingDelete = source }) {
                            Text(stringResource(R.string.basemap_delete))
                        }
                    }
                }
            }
        }
        TextButton(onClick = { showAddDialog = true }) {
            Text(stringResource(R.string.basemap_add))
        }
        HorizontalDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = MbSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.basemap_cache),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = stringResource(
                        R.string.basemap_cache_stats,
                        state.cache.fileCount,
                        BasemapViewModel.formatBytes(state.cache.totalBytes),
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = state.tileCacheEnabled, onCheckedChange = onCacheEnabled)
        }
        TextButton(onClick = onClearCache, modifier = Modifier.padding(bottom = MbSpacing.section)) {
            Text(stringResource(R.string.basemap_clear_cache))
        }
    }

    if (showAddDialog) {
        CustomBasemapDialog(
            error = state.addError,
            busy = adding,
            onDismiss = {
                showAddDialog = false
                onDismissAddError()
            },
            onConfirm = { name, url ->
                // 等校验结果：成功才关，失败把原因留在对话框里
                scope.launch {
                    adding = true
                    try {
                        if (onAdd(name, url)) {
                            showAddDialog = false
                        }
                    } finally {
                        adding = false
                    }
                }
            },
        )
    }

    pendingDelete?.let { source ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.basemap_delete)) },
            text = { Text(stringResource(R.string.basemap_delete_confirm, source.name)) },
            confirmButton = {
                TextButton(onClick = {
                    onDelete(source.id)
                    pendingDelete = null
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
}

/** 添加自定义瓦片源的对话框：名称 + 地址模板。 */
@Composable
fun CustomBasemapDialog(
    error: String?,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.basemap_add)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(MbSpacing.sm)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.basemap_name)) },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text(stringResource(R.string.basemap_url)) },
                    placeholder = { Text(stringResource(R.string.basemap_url_hint)) },
                    singleLine = true,
                )
                error?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name, url) },
                enabled = !busy && name.isNotBlank() && url.isNotBlank(),
            ) {
                Text(stringResource(R.string.action_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}
