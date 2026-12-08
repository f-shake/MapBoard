package com.fshake.mapboard.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fshake.mapboard.R
import com.fshake.mapboard.domain.model.MapSettings
import com.fshake.mapboard.domain.model.SpeedUnit
import com.fshake.mapboard.service.BackgroundLocationState
import com.fshake.mapboard.service.TrackPermissions
import com.fshake.mapboard.ui.basemap.BasemapPanel
import com.fshake.mapboard.ui.basemap.BasemapViewModel
import com.fshake.mapboard.ui.components.MbIcon
import com.fshake.mapboard.ui.resolve
import com.fshake.mapboard.ui.theme.MbSpacing

/** 设置页：地图 / 轨迹记录 / 关于三段。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    modifier: Modifier = Modifier,
    /**
     * 跟随位置：它作用在地图（蓝点）上，状态由地图侧持有，所以由宿主传进来。
     *
     * 放在设置而不放轨迹抽屉（用户 2026-12-06 要求）：它是“一直有效”的地图行为，
     * 不是某一次记录的一部分。
     */
    followEnabled: Boolean = false,
    onToggleFollow: (Boolean) -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // 后台定位档位：进页面查一次，从系统设置回来再查一次（用户可能刚把“仅在使用时”改掉）
    val context = LocalContext.current
    var backgroundState by remember { mutableStateOf(TrackPermissions.backgroundState(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        backgroundState = TrackPermissions.backgroundState(context)
    }
    var scaleDialog by remember { mutableStateOf(false) }
    /** 正在编辑的整型设置项；null = 没有输入框。 */
    var numberField by remember { mutableStateOf<NumberField?>(null) }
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
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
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
            modifier = Modifier
                .fillMaxSize()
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
                title = stringResource(R.string.settings_scale_bar),
                subtitle = stringResource(R.string.settings_scale_bar_desc),
                checked = state.settings.showScaleBar,
                onCheckedChange = viewModel::setShowScaleBar,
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
                title = stringResource(R.string.settings_keep_screen_on),
                subtitle = stringResource(R.string.settings_keep_screen_on_desc),
                checked = state.settings.keepScreenOn,
                onCheckedChange = viewModel::setKeepScreenOn,
            )
            HorizontalDivider()
            SwitchRow(
                title = stringResource(R.string.settings_background_exit),
                subtitle = stringResource(R.string.settings_background_exit_desc),
                checked = state.settings.exitWhenBackgrounded,
                onCheckedChange = viewModel::setExitWhenBackgrounded,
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
            // 三组各有标题：地图（底图、比例尺、前面那些开关）、轨迹记录、关于。
            // 只有轨迹组有标题时，「关于」会被读成轨迹组的一部分（用户 2026-12-06 指出）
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
            // 定位实现：开关关掉时用应用自己的 LocationManager。小米等 ROM 会在熄屏后掐掉
            // 这条注册，改用 Play 服务的融合定位能绕开——没有 Play 服务的机器上置灰，
            // 免得留下一个“能开却永远不生效”的开关。
            SwitchRow(
                title = stringResource(R.string.settings_google_fused),
                subtitle = stringResource(
                    if (state.googleFusedAvailable) {
                        R.string.settings_google_fused_desc
                    } else {
                        R.string.settings_google_fused_unavailable
                    },
                ),
                checked = state.settings.useGoogleFusedLocation,
                onCheckedChange = viewModel::setUseGoogleFusedLocation,
                enabled = state.googleFusedAvailable,
            )
            SpeedUnitRow(
                current = state.settings.speedUnit,
                onChange = viewModel::setSpeedUnit,
            )
            HorizontalDivider()
            SwitchRow(
                title = stringResource(R.string.settings_follow),
                subtitle = stringResource(R.string.settings_follow_desc),
                checked = followEnabled,
                onCheckedChange = onToggleFollow,
            )
            HorizontalDivider()
            ValueRow(
                title = stringResource(R.string.settings_record_distance),
                subtitle = stringResource(R.string.settings_record_distance_desc),
                value = "${state.settings.minRecordDistanceMeters} m",
                onClick = { numberField = NumberField.DISTANCE },
            )
            HorizontalDivider()
            ValueRow(
                title = stringResource(R.string.settings_record_interval),
                subtitle = stringResource(R.string.settings_record_interval_desc),
                value = "${state.settings.minRecordIntervalSeconds} s",
                onClick = { numberField = NumberField.INTERVAL },
            )
            HorizontalDivider()
            ValueRow(
                title = stringResource(R.string.settings_notification_interval),
                subtitle = stringResource(R.string.settings_notification_interval_desc),
                value = "${state.settings.notificationIntervalSeconds} s",
                onClick = { numberField = NumberField.NOTIFICATION },
            )
            // 后台定位：这一档决定锁屏后还能不能取到位置。小米把“仅在使用时”当成
            // “后台进程一律不给定位”，记录会断在锁屏那一刻，所以必须让人看得见、改得动。
            if (backgroundState != BackgroundLocationState.UNSUPPORTED) {
                HorizontalDivider()
                ValueRow(
                    title = stringResource(R.string.settings_background_location),
                    subtitle = stringResource(R.string.settings_background_location_desc),
                    value = stringResource(
                        if (backgroundState == BackgroundLocationState.ALWAYS) {
                            R.string.settings_background_location_always
                        } else {
                            R.string.settings_background_location_foreground
                        },
                    ),
                    onClick = { TrackPermissions.openAppSettings(context) },
                )
            }
            HorizontalDivider()
            // 关于：单独一组（版本号 + 诊断入口），不再挂在轨迹设置后面
            Text(
                text = stringResource(R.string.settings_about_section),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = MbSpacing.md),
            )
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

    numberField?.let { field ->
        NumberDialog(
            title = stringResource(field.titleRes),
            initial = field.current(state.settings).toString(),
            error = state.numberError?.resolve(),
            onDismiss = {
                numberField = null
                viewModel.clearNumberError()
            },
            onConfirm = { text ->
                if (field.submit(viewModel, text)) {
                    numberField = null
                }
            },
        )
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

/** 一行“标题 + 当前值 + 编辑”：数值类设置项共用，避免每项写一遍同样的排版。 */
@Composable
private fun ValueRow(
    title: String,
    subtitle: String,
    value: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = MbSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onClick) {
            Text(value)
        }
    }
}

/** 设置里的整型参数；每项自带标题、当前值与“怎么存”。 */
private enum class NumberField(val titleRes: Int) {
    DISTANCE(R.string.settings_record_distance) {
        override fun current(settings: MapSettings): Int = settings.minRecordDistanceMeters
        override fun submit(viewModel: SettingsViewModel, text: String): Boolean =
            viewModel.setMinRecordDistance(text)
    },
    INTERVAL(R.string.settings_record_interval) {
        override fun current(settings: MapSettings): Int = settings.minRecordIntervalSeconds
        override fun submit(viewModel: SettingsViewModel, text: String): Boolean =
            viewModel.setMinRecordInterval(text)
    },
    NOTIFICATION(R.string.settings_notification_interval) {
        override fun current(settings: MapSettings): Int = settings.notificationIntervalSeconds
        override fun submit(viewModel: SettingsViewModel, text: String): Boolean =
            viewModel.setNotificationInterval(text)
    },
    ;

    abstract fun current(settings: MapSettings): Int

    abstract fun submit(viewModel: SettingsViewModel, text: String): Boolean
}

/** 单个整数的输入框；校验失败时把原因挂在输入框下面，关掉才清。 */
@Composable
private fun NumberDialog(
    title: String,
    initial: String,
    error: String?,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    isError = error != null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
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

@Composable
private fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
    enabled: Boolean = true,
) {    Row(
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
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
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





