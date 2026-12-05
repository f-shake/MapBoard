package com.fshake.mapboard.ui.map

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fshake.mapboard.R
import com.fshake.mapboard.domain.model.ImportSource
import com.fshake.mapboard.service.FtpPermissions
import com.fshake.mapboard.ui.SystemBarIcons
import com.fshake.mapboard.ui.basemap.BasemapPanel
import com.fshake.mapboard.ui.basemap.BasemapViewModel
import com.fshake.mapboard.ui.files.FilesPanel
import com.fshake.mapboard.ui.files.FilesViewModel
import com.fshake.mapboard.ui.layers.LayerPanel
import com.fshake.mapboard.ui.map.components.MapActions
import com.fshake.mapboard.ui.map.components.MapSurface
import com.fshake.mapboard.ui.map.components.ScaleBar
import com.fshake.mapboard.ui.map.components.ScaleBarScrim
import com.fshake.mapboard.ui.map.components.SelectionCard
import com.fshake.mapboard.ui.project.EmptyProject
import com.fshake.mapboard.ui.project.ImportDialog
import com.fshake.mapboard.ui.project.PACKAGE_MIME_TYPES
import com.fshake.mapboard.ui.project.displayNameOf
import com.fshake.mapboard.ui.resolve
import com.fshake.mapboard.ui.theme.MbSpacing
import kotlinx.coroutines.launch

/**
 * 主地图页：地图 + 浮层按钮 + 底部抽屉（图层/底图）+ 摘要卡。
 *
 * 空工程时整屏换成导入引导；导入对话框不可取消（解包与替换是原子的）。
 * 有工程之后换包走左上角工程名菜单里的“导入地图包”。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreen(
    onOpenSettings: () -> Unit,
    onOpenAttributeTable: (layerId: String, layerName: String) -> Unit,
    modifier: Modifier = Modifier,
    savedStateHandle: SavedStateHandle,
    viewModel: MapViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // 地图底下是深色影像 → 白色图标；空工程与加载中是浅色底 → 深色图标
    SystemBarIcons(lightIcons = !state.hasProject)
    val basemapViewModel: BasemapViewModel = hiltViewModel()
    val basemapState by basemapViewModel.state.collectAsStateWithLifecycle()
    val filesViewModel: FilesViewModel = hiltViewModel()
    val filesState by filesViewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val notImplementedText = stringResource(R.string.layers_menu_later)
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var showLayers by remember { mutableStateOf(false) }
    var showBasemap by remember { mutableStateOf(false) }
    var showFiles by remember { mutableStateOf(false) }
    var showProjectMenu by remember { mutableStateOf(false) }
    // 从文件通道导入成功后自动打开图层面板：换完包最想看的就是新工程有哪些层
    var openLayersAfterImport by remember { mutableStateOf(false) }
    // 抽屉内容的高度上限：不设上限时内容比屏幕高，列表滚不动、抽屉里的提示也会掉到屏幕外。
    // 用 LocalWindowInfo 而不是 Configuration.screenHeightDp：后者按 targetSdk 有不同的
    // inset 语义且会取整，lint 直接判错（ConfigurationScreenWidthHeight）。
    val windowHeightPx = LocalWindowInfo.current.containerSize.height
    val sheetMaxHeight = with(LocalDensity.current) { (windowHeightPx * 0.9f).toDp() }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            viewModel.importPackage(ImportSource.Picked(uri.toString(), displayNameOf(context, uri)))
        }
    }

    // 通知权限只影响“通知栏里有没有停止按钮”，被拒也要把 FTP 开起来；
    // 拒绝时补一句提示，否则用户会以为服务没起来
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!granted) {
            filesViewModel.onNotificationDenied()
        }
        filesViewModel.startFtp()
    }

    // 导入结束（成功或失败）都要消费掉这个标志位：一直留着 true 的话，下一次随便什么
    // 成功导入都会把图层面板弹出来，哪怕那次不是从文件通道发起的
    LaunchedEffect(state.import.running, state.import.error) {
        if (!openLayersAfterImport || state.import.running) {
            return@LaunchedEffect
        }
        if (state.import.error == null) {
            showLayers = true
        }
        openLayersAfterImport = false
    }

    // 属性表点“定位”：属性表页把参数写进本页的 savedStateHandle 再返回
    val locateLayer by savedStateHandle.getStateFlow<String?>(KEY_LOCATE_LAYER, null).collectAsStateWithLifecycle()
    val locateId by savedStateHandle.getStateFlow<Long?>(KEY_LOCATE_OBJECT, null).collectAsStateWithLifecycle()
    LaunchedEffect(locateLayer, locateId) {
        val layer = locateLayer
        val objectId = locateId
        if (layer != null && objectId != null) {
            viewModel.locateFeature(layer, objectId)
            savedStateHandle.set(KEY_LOCATE_LAYER, null)
            savedStateHandle.set(KEY_LOCATE_OBJECT, null)
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { viewModel.saveState() }

    // 文案在组合里解析：ViewModel 只给资源 id，不碰 Context
    val messageText = state.message?.resolve()
    val unavailableText = state.unavailableNotice?.resolve()
    LaunchedEffect(state.message) {
        messageText?.let {
            snackbar.showSnackbar(it)
            viewModel.dismissMessage()
        }
    }
    LaunchedEffect(state.unavailableNotice) {
        unavailableText?.let {
            snackbar.showSnackbar(it)
            viewModel.dismissUnavailableNotice()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        when {
            state.hasProject -> {
                MapSurface(
                    arcGISMap = viewModel.arcGISMap,
                    canRotate = state.settings.canRotate,
                    onReady = viewModel::attachProxy,
                    onExtent = viewModel::onExtentChanged,
                    onScale = viewModel::onScaleChanged,
                    onUnitsPerDip = viewModel::onUnitsPerDipChanged,
                    onRotation = viewModel::onRotationChanged,
                    onTap = viewModel::onTap,
                    modifier = Modifier.fillMaxSize(),
                )
                // 比例尺压在地图左下角（纯裁剪版，无窄条遮挡）
                ScaleBarScrim(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .safeDrawingPadding()
                        .padding(MbSpacing.md),
                ) {
                    ScaleBar(
                        unitsPerDip = state.snapshot.unitsPerDip,
                        scale = state.snapshot.scale,
                    )
                }
                // 左上角工程名：点开是工程级动作（换包），没有再占一个浮层按钮
                if (state.packageName != null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .safeDrawingPadding()
                            .padding(start = MbSpacing.page, top = MbSpacing.sm),
                    ) {
                        Text(
                            text = "${state.packageName.orEmpty()} ▾",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .clip(MaterialTheme.shapes.small)
                                .clickable { showProjectMenu = true }
                                .background(
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
                                    shape = MaterialTheme.shapes.small,
                                )
                                .padding(horizontal = MbSpacing.sm, vertical = MbSpacing.xs),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        DropdownMenu(
                            expanded = showProjectMenu,
                            onDismissRequest = { showProjectMenu = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.map_action_import)) },
                                onClick = {
                                    showProjectMenu = false
                                    picker.launch(PACKAGE_MIME_TYPES)
                                },
                            )
                        }
                    }
                }
                MapActions(
                    onZoomIn = { viewModel.zoomBy(3.0) },
                    onZoomInFast = { viewModel.zoomBy(10.0) },
                    onZoomOut = { viewModel.zoomBy(1.0 / 3.0) },
                    onZoomOutFast = { viewModel.zoomBy(1.0 / 10.0) },
                    onZoomAll = viewModel::zoomToAll,
                    onLayers = { showLayers = true },
                    onBasemap = {
                        basemapViewModel.refresh()
                        showBasemap = true
                    },
                    onFiles = { showFiles = true },
                    onSettings = onOpenSettings,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .safeDrawingPadding(),
                )
                state.selection?.let { selection ->
                    SelectionCard(
                        selection = selection,
                        onOpenAttributes = {
                            onOpenAttributeTable(selection.layerId, selection.title)
                        },
                        onClose = viewModel::clearSelection,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .safeDrawingPadding(),
                    )
                }
            }

            state.loading -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }

            else -> EmptyProject(onPickPackage = { picker.launch(PACKAGE_MIME_TYPES) })
        }

        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .safeDrawingPadding(),
        )
    }

    if (showLayers) {
        // 必须直接全展开：半展开时面板只有半屏高，而内容（27 层）比面板高，
        // 第 14 行之后和面板里的提示都会落到屏幕外且滚不到——A3-1 的根因就在这
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        // 面板是独立 Dialog 窗口（M3 1.4 的 ModalBottomSheet），
        // 提示必须由面板自己的 SnackbarHost 显示，否则会被面板整条盖住
        val sheetSnackbar = remember { SnackbarHostState() }
        ModalBottomSheet(
            onDismissRequest = { showLayers = false },
            sheetState = sheetState,
            // 系统栏内边距由面板自己的 safeDrawingPadding 补一次；这里再加一遍会多出一条空白
            contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = sheetMaxHeight),
            ) {
                LayerPanel(
                    state = state,
                    onToggleLayer = viewModel::toggleLayer,
                    onToggleGroup = viewModel::toggleGroup,
                    onToggleExpanded = viewModel::toggleGroupExpanded,
                    onSetGrouped = viewModel::setGrouped,
                    onOpenAttributes = { layer ->
                        showLayers = false
                        onOpenAttributeTable(layer.id.value, layer.displayName)
                    },
                    onNotImplemented = {
                        scope.launch { sheetSnackbar.showSnackbar(notImplementedText) }
                    },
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
                    .heightIn(max = sheetMaxHeight),
            ) {
                BasemapPanel(
                    state = basemapState,
                    onSelect = { basemapViewModel.select(it) },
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

    if (showFiles) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val sheetSnackbar = remember { SnackbarHostState() }
        val filesMessage = filesState.message?.resolve()
        LaunchedEffect(filesState.message) {
            filesMessage?.let {
                sheetSnackbar.showSnackbar(it)
                filesViewModel.dismissMessage()
            }
        }
        // 每次打开都重读一次：地址会随 Wi-Fi/热点切换变化，文件列表也可能刚被上传过
        LaunchedEffect(Unit) { filesViewModel.onOpened() }
        // 关掉抽屉就停掉 1.5 s 轮询，别在后台一直列目录
        DisposableEffect(Unit) { onDispose { filesViewModel.onClosed() } }
        ModalBottomSheet(
            onDismissRequest = { showFiles = false },
            sheetState = sheetState,
            contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = sheetMaxHeight),
            ) {
                FilesPanel(
                    state = filesState,
                    onStartFtp = {
                        if (FtpPermissions.needsNotificationPermission(context)) {
                            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            filesViewModel.startFtp()
                        }
                    },
                    onStopFtp = filesViewModel::stopFtp,
                    onRefresh = filesViewModel::refresh,
                    onImport = { name ->
                        showFiles = false
                        openLayersAfterImport = true
                        viewModel.importFromInbox(name)
                    },
                    onDelete = filesViewModel::delete,
                    onDismissError = filesViewModel::dismissError,
                    onCancelDelete = filesViewModel::cancelDelete,
                    onConfirmDelete = filesViewModel::confirmDelete,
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

    if (state.import.running || state.import.error != null) {
        ImportDialog(import = state.import, onDismissError = viewModel::dismissImport)
    }

    // 启动时打不开工程（文件损坏、缺库）与导入失败是两件事，标题不能共用
    state.error?.let { message ->
        AlertDialog(
            onDismissRequest = viewModel::dismissError,
            title = { Text(stringResource(R.string.map_load_failed)) },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = viewModel::dismissError) {
                    Text(stringResource(R.string.action_confirm))
                }
            },
        )
    }
}

/** 属性表“定位”用的两个键，必须与属性表页写入的一致。 */
const val KEY_LOCATE_LAYER: String = "locateLayerId"
const val KEY_LOCATE_OBJECT: String = "locateObjectId"
