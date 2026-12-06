package com.fshake.mapboard.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fshake.mapboard.R
import com.fshake.mapboard.domain.model.SpeedUnit
import com.fshake.mapboard.ui.basemap.BasemapPanel
import com.fshake.mapboard.ui.basemap.BasemapViewModel
import com.fshake.mapboard.ui.components.MbIcon
import com.fshake.mapboard.ui.resolve
import com.fshake.mapboard.ui.theme.MbSpacing

/** 设置页：四项开关/数值 + 关于。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    modifier: Modifier = Modifier,
    /** 放在抽屉里时隐藏自带的标题栏：抽屉已经有一条拖动条与圆角，再顶一个标题栏会很重。 */
    embedded: Boolean = false,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var scaleDialog by remember { mutableStateOf(false) }
    // 底图设置从地图页底栏挪到这里（2026-12-06 用户要求）：它属于“设置”，不该占一个底栏格子
    var showBasemap by remember { mutableStateOf(false) }
    val basemapViewModel: BasemapViewModel = hiltViewModel()
    val basemapState by basemapViewModel.state.collectAsStateWithLifecycle()
    val basemapName = basemapState.sources.firstOrNull { it.id == basemapState.selectedId }?.name
    // 抽屉复用同一个 ViewModel（不再每次进路由新建）：打开一次就重算一次缓存统计，
    // 否则“N 个文件 / X MB”会停在第一次打开时的数字
    LaunchedEffect(Unit) { viewModel.refreshCache() }
    LaunchedEffect(showBasemap) {
        if (showBasemap) {
            basemapViewModel.refresh()
        }
    }
    val snackbar = remember { SnackbarHostState() }
    val messageText = state.message?.resolve()
    LaunchedEffect(state.message) {
        messageText?.let {
            snackbar.showSnackbar(it)
            viewModel.dismissMessage()
        }
    }

    Scaffold(
        // 嵌在抽屉里时不要 fillMaxSize：外层给了内容自适应的高度上限，
        // 这里再撑满会让抽屉固定占 90% 高、内容少时底部一大片空白
        modifier = if (embedded) modifier else modifier.fillMaxSize(),
        topBar = {
            if (!embedded) TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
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
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            // 抽屉里不要 fillMaxSize：那会顶满外层给的 90% 高度，内容少时底部一片空白。
            // 普通页面（非 embedded）仍按整页铺开。
            modifier = (if (embedded) Modifier else Modifier.fillMaxSize())
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = MbSpacing.page),
        ) {
            // 每个设置项都落在某个组下面（用户 2026-12-06 要求）：页面按“地图 / 轨迹 / 关于”三段读
            Text(
                text = stringResource(R.string.settings_map_section),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = MbSpacing.md),
            )
            SwitchRow(
                title = stringResource(R.string.settings_rotate),
                checked = state.settings.canRotate,
                onCheckedChange = viewModel::setCanRotate,
            )
            HorizontalDivider()
            SwitchRow(
                title = stringResource(R.string.settings_snapping),
                subtitle = stringResource(R.string.settings_snapping_desc),
                checked = state.settings.snappingEnabled,
                onCheckedChange = viewModel::setSnapping,
            )
            HorizontalDivider()
            SwitchRow(
                title = stringResource(R.string.settings_cache),
                subtitle = stringResource(
                    R.string.basemap_cache_stats,
                    state.cacheFileCount,
                    BasemapViewModel.formatBytes(state.cacheBytes),
                ),
                checked = state.settings.tileCacheEnabled,
                onCheckedChange = viewModel::setTileCacheEnabled,
            )
            TextButton(onClick = viewModel::clearCache) {
                Text(stringResource(R.string.basemap_clear_cache))
            }
            HorizontalDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = MbSpacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.map_action_basemap),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    basemapName?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                TextButton(onClick = { showBasemap = true }) {
                    Text(stringResource(R.string.action_edit))
                }
            }
            HorizontalDivider()
            // 分组标题只出现在“轨迹”这一组：前面的开关都属于地图，用户扫一眼就知道
            // 从这里开始是另一类设置，不需要给每组都加标题把页面切碎
            Text(
                text = stringResource(R.string.settings_track_section),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = MbSpacing.md),
            )
            SwitchRow(
                title = stringResource(R.string.settings_high_accuracy),
                subtitle = stringResource(R.string.settings_high_accuracy_desc),
                checked = state.settings.onlyHighAccuracySource,
                onCheckedChange = viewModel::setOnlyHighAccuracySource,
            )
            SpeedUnitRow(
                current = state.settings.speedUnit,
                onChange = viewModel::setSpeedUnit,
            )
            HorizontalDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = MbSpacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_max_scale),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = "1:${state.settings.maxScale.toInt()}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = { scaleDialog = true }) {
                    Text(stringResource(R.string.action_edit))
                }
            }
            HorizontalDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = MbSpacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_about),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = "${state.versionName}（${state.versionCode}）",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onOpenDiagnostics) {
                    Text(stringResource(R.string.settings_diagnostics))
                }
            }
        }
    }

    if (scaleDialog) {
        MaxScaleDialog(
            initial = state.settings.maxScale,
            error = state.maxScaleError?.resolve(),
            onDismiss = {
                scaleDialog = false
                viewModel.clearMaxScaleError()
            },
            onConfirm = { text ->
                if (viewModel.setMaxScale(text)) {
                    scaleDialog = false
                }
            },
        )
    }

    // 底图抽屉：与地图页原来那张是同一个面板，只是入口换到设置里
    if (showBasemap) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val sheetSnackbar = remember { SnackbarHostState() }
        val sheetMessage = basemapState.message?.resolve()
        LaunchedEffect(basemapState.message) {
            sheetMessage?.let {
                sheetSnackbar.showSnackbar(it)
                basemapViewModel.dismissMessage()
            }
        }
        ModalBottomSheet(
            onDismissRequest = { showBasemap = false },
            sheetState = sheetState,
            contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp),
            ) {
                BasemapPanel(
                    state = basemapState,
                    onSelect = basemapViewModel::select,
                    onAdd = basemapViewModel::add,
                    onDelete = basemapViewModel::delete,
                    onCacheEnabled = basemapViewModel::setTileCacheEnabled,
                    onClearCache = basemapViewModel::clearCache,
                    onDismissAddError = basemapViewModel::clearAddError,
                    modifier = Modifier.safeDrawingPadding(),
                )
                SnackbarHost(
                    hostState = sheetSnackbar,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .safeDrawingPadding(),
                )
            }
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = MbSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            subtitle?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SpeedUnitRow(current: SpeedUnit, onChange: (SpeedUnit) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = MbSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = stringResource(R.string.settings_speed_unit), style = MaterialTheme.typography.bodyLarge)
            Text(
                text = stringResource(R.string.settings_speed_unit_desc),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(MbSpacing.xs)) {
            FilterChip(
                selected = current == SpeedUnit.KILOMETERS_PER_HOUR,
                onClick = { onChange(SpeedUnit.KILOMETERS_PER_HOUR) },
                label = { Text("km/h") },
            )
            FilterChip(
                selected = current == SpeedUnit.METERS_PER_SECOND,
                onClick = { onChange(SpeedUnit.METERS_PER_SECOND) },
                label = { Text("m/s") },
            )
        }
    }
}

@Composable
private fun MaxScaleDialog(
    initial: Double,
    error: String?,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial.toInt().toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_max_scale)) },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    isError = error != null,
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
            TextButton(onClick = { onConfirm(text) }) {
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





