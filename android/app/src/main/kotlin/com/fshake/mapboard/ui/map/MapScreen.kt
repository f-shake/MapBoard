package com.fshake.mapboard.ui.map

import android.Manifest
import android.os.Build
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
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.arcgismaps.toolkit.geoviewcompose.rememberLocationDisplay
import com.fshake.mapboard.R
import com.fshake.mapboard.domain.error.TrackError
import com.fshake.mapboard.domain.model.ImportSource
import com.fshake.mapboard.service.FtpPermissions
import com.fshake.mapboard.service.TrackPermissions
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
import com.fshake.mapboard.ui.map.components.TrackBar
import com.fshake.mapboard.ui.project.EmptyProject
import com.fshake.mapboard.ui.project.ImportDialog
import com.fshake.mapboard.ui.project.PACKAGE_MIME_TYPES
import com.fshake.mapboard.ui.project.displayNameOf
import com.fshake.mapboard.ui.resolve
import com.fshake.mapboard.ui.theme.MbSpacing
import com.fshake.mapboard.ui.track.TrackPanel
import com.fshake.mapboard.ui.track.TrackViewModel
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
    val trackViewModel: TrackViewModel = hiltViewModel()
    val trackState by trackViewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val notImplementedText = stringResource(R.string.layers_menu_later)
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var showLayers by remember { mutableStateOf(false) }
    var showBasemap by remember { mutableStateOf(false) }
    var showFiles by remember { mutableStateOf(false) }
    var showTrack by remember { mutableStateOf(false) }
    var showProjectMenu by remember { mutableStateOf(false) }
    // 导出走系统文件选择器：先在面板里记下要导出哪一条，选择器回来了再带 uri 调 VM。
    // 必须可保存：系统文件选择器期间 Activity 可能被重建（旋转、分屏改尺寸），用 remember
    // 会在新组合里读到 null，于是“既没导出也没提示”，用户以为保存成功了。
    var pendingExportId by rememberSaveable { mutableStateOf<Long?>(null) }
    // 蓝点、精度圈、朝向都由 Esri 的 LocationDisplay 画；数据源在 :data 里桥接我们自己的
    // LocationManager 采样流（见 MapRepositoryImpl），屏幕关掉时它自己停，记录不受影响
    val locationDisplay = rememberLocationDisplay { }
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

    // 轨迹：FINE 才是“能记录”的判据（只有大致位置时 GPS 是模糊的，记了也是废点）
    // 继续记录（续记未结束会话）走的是同一道门禁：少了它，权限被撤之后点“继续”会建出一个
    // 永远没有点的“记录中”会话，还起着一个 location 前台服务。
    // 同样必须可保存：点「继续上次」→ 拉起权限框 → 用户旋转设备 → 结果回调落在新组合里。
    // 用 remember 会读到 false，把“续记”退化成“开新记录”，库里于是多出一条 recording 会话。
    var pendingResume by rememberSaveable { mutableStateOf(false) }
    // 用户刚从“去设置”那一趟回来：ON_RESUME 时要重查一次权限（§6.2）。
    // 必须可保存：跳设置期间 Activity 可能被重建。
    var awaitingPermissionReturn by rememberSaveable { mutableStateOf(false) }
    // 通知权限只影响“有没有常驻通知”，被拒也照常开始记录，但要告诉用户看不到通知（§7 E9）。
    // 先声明它：FINE 的回调里要接着申请通知权限
    val trackNotificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!granted) {
            trackViewModel.onNotificationDenied()
        }
        if (pendingResume) trackViewModel.resume() else trackViewModel.start()
    }
    val fineLocationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        if (grants[Manifest.permission.ACCESS_FINE_LOCATION] == true) {
            // FINE 到手之后还要看通知权限：Android 13+ 首次记录必须申请，否则用户看不到
            // 常驻通知与通知栏里的“停止”
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                TrackPermissions.needsNotification(context)
            ) {
                trackNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else if (pendingResume) {
                trackViewModel.resume()
            } else {
                trackViewModel.start()
            }
        } else {
            trackViewModel.onLocationPermissionDenied()
        }
    }
    // 导出：面板先记下要导出哪一条，选择器回来了再带 uri 调 VM（VM 不碰 SAF）
    val trackExportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/gpx+xml"),
    ) { uri ->
        val id = pendingExportId
        pendingExportId = null
        if (uri != null && id != null) {
            trackViewModel.export(id, uri.toString())
        }
    }
    val requestStart: (Boolean) -> Unit = { isResume ->
        pendingResume = isResume
        when {
            !TrackPermissions.hasFineLocation(context) -> fineLocationPermission.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                ),
            )

            // 版本判断写在前面：POST_NOTIFICATIONS 是 API 33 才有的常量（lint InlinedApi），
            // needsNotification() 内部已经判过 33+，这里只是让 lint 也看得见
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                TrackPermissions.needsNotification(context) ->
                trackNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)

            isResume -> trackViewModel.resume()
            else -> trackViewModel.start()
        }
    }
    val startRecording: () -> Unit = { requestStart(false) }
    // 从系统设置回来重查一次权限（§6.2），不再让用户自己再点一次「开始记录」。
    // 用“去过设置”的一次性标志而不是无条件重查：权限框自己的 onResume 也会走到这里，
    // 无条件重查会在用户点“拒绝”之后立刻再弹一次，变成死循环。
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (awaitingPermissionReturn) {
            awaitingPermissionReturn = false
            if (TrackPermissions.hasFineLocation(context)) {
                requestStart(pendingResume)
            } else {
                // 还是没给：重新弹 E1，而不是静默当成用户已放弃
                trackViewModel.onLocationPermissionDenied()
            }
        }
    }
    // 跟随是 Esri 的 autoPanMode，只有具体实现拿得到 LocationDisplay，所以在这里桥两个方向：
    // 开关 → SDK（这一条），以及 SDK 自己退回 Off 之后 → 开关（syncFollow）
    LaunchedEffect(trackState.follow) { viewModel.setFollowEnabled(trackState.follow) }
    LaunchedEffect(Unit) {
        viewModel.followEnabled.collect { enabled -> trackViewModel.syncFollow(enabled) }
    }
    // 抽屉没打开时的轨迹提示要在地图页自己弹，否则从通知栏停止、GPX 生成失败这类提示会一直
    // 躺在状态里，直到下次打开抽屉才出现
    val trackMessageText = trackState.message?.resolve()
    if (!showTrack) {
        LaunchedEffect(trackState.message) {
            trackMessageText?.let {
                snackbar.showSnackbar(it)
                trackViewModel.dismissMessage()
            }
        }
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
                    locationDisplay = locationDisplay,
                    graphicsOverlays = viewModel.trackOverlays,
                    onReady = { proxy ->
                        viewModel.attachProxy(proxy)
                        // 地图视图就绪后再接定位源：dataSource 一设上，蓝点就开始跟采样走
                        viewModel.attachLocationDisplay(locationDisplay)
                    },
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
                    onTrack = {
                        showTrack = true
                    },
                    onLocate = viewModel::centerOnLocation,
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
                // 记录中：右下角一条紧凑统计，点开抽屉，右侧按钮就地停止。
                // 读 liveStats 而不是 stats：记录中点开历史轨迹时，stats 会变成那条轨迹的数字，
                // 浮条是“正在记录”的唯一指示，不能跟着变、也不能冻住。
                TrackBar(
                    stats = trackState.liveStats,
                    recording = trackState.recording,
                    onOpen = {
                        showTrack = true
                    },
                    onStop = trackViewModel::stop,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .safeDrawingPadding()
                        .padding(MbSpacing.md),
                )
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

    if (showTrack) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val sheetSnackbar = remember { SnackbarHostState() }
        // 每次打开重读列表与未结束会话：记录中列表里会多出正在写的那一行
        LaunchedEffect(Unit) { trackViewModel.onOpened() }
        ModalBottomSheet(
            onDismissRequest = { showTrack = false },
            sheetState = sheetState,
            contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = sheetMaxHeight),
            ) {
                TrackPanel(
                    state = trackState,
                    snackbarHostState = sheetSnackbar,
                    onStart = startRecording,
                    onStop = trackViewModel::stop,
                    onResume = { requestStart(true) },
                    onFinishLeftover = trackViewModel::finishLeftover,
                    onHide = trackViewModel::hideTrack,
                    onSelect = { id ->
                        trackViewModel.select(id)
                        // 点开一条历史轨迹的目的就是看它：收起抽屉把地图让出来（计划 §6.5）
                        showTrack = false
                    },
                    onDelete = trackViewModel::delete,
                    onExport = { id ->
                        pendingExportId = id
                        val name = trackState.sessions.firstOrNull { it.id == id }?.name ?: "track"
                        trackExportPicker.launch("$name.gpx")
                    },
                    onRetryGpx = trackViewModel::retryGpx,
                    onToggleFollow = { enabled ->
                        if (enabled != trackState.follow) trackViewModel.toggleFollow()
                    },
                    onDismissMessage = trackViewModel::dismissMessage,
                    onBack = trackViewModel::dismissBlocked,
                    modifier = Modifier.safeDrawingPadding(),
                )
            }
        }
    }

    // 轨迹的失败要分两类：权限/定位关掉需要引导去设置，其余给一个“知道了”就够
    trackState.error?.let { error ->
        val openSettings: (() -> Unit)? = when (error) {
            TrackError.FinePermissionMissing -> ({ TrackPermissions.openAppSettings(context) })
            TrackError.LocationServicesOff -> ({ TrackPermissions.openLocationSettings(context) })
            else -> null
        }
        AlertDialog(
            onDismissRequest = trackViewModel::dismissError,
            title = {
                Text(
                    stringResource(
                        if (error is TrackError.FinePermissionMissing) {
                            R.string.track_permission_title
                        } else {
                            R.string.track_title
                        },
                    ),
                )
            },
            text = { Text(error.userMessage()) },
            confirmButton = {
                TextButton(
                    onClick = {
                        openSettings?.invoke()
                        // 从系统设置回来要自动重查一次（§6.2）：置位后由下面的 ON_RESUME 接手
                        awaitingPermissionReturn = openSettings != null
                        trackViewModel.dismissError()
                    },
                ) {
                    Text(
                        stringResource(
                            if (openSettings != null) R.string.track_action_open_settings else R.string.action_confirm,
                        ),
                    )
                }
            },
            dismissButton = if (openSettings != null) {
                {
                    TextButton(onClick = trackViewModel::dismissError) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            } else {
                null
            },
        )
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
