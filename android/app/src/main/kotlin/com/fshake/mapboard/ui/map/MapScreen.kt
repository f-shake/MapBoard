package com.fshake.mapboard.ui.map

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.core.net.toUri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import com.fshake.mapboard.ui.components.MapBoardSheet
import com.fshake.mapboard.ui.components.rememberAnimatedSheetDismiss
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.fshake.mapboard.ui.components.rememberMapBoardSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.arcgismaps.toolkit.geoviewcompose.rememberLocationDisplay
import com.arcgismaps.mapping.view.geometryeditor.GeometryEditor
import com.fshake.mapboard.R
import com.fshake.mapboard.domain.error.TrackError
import com.fshake.mapboard.domain.model.ImportSource
import com.fshake.mapboard.domain.model.LayerEntry
import com.fshake.mapboard.domain.model.MeasureMode
import com.fshake.mapboard.domain.model.MeasureState
import com.fshake.mapboard.domain.model.TrackSessionState
import com.fshake.mapboard.domain.query.FeatureQuery
import com.fshake.mapboard.domain.query.QueryWhereBuilder
import com.fshake.mapboard.domain.repo.FollowMode
import com.fshake.mapboard.service.BackgroundLocationState
import com.fshake.mapboard.service.FtpPermissions
import com.fshake.mapboard.service.TrackPermissions
import com.fshake.mapboard.ui.SystemBarIcons
import com.fshake.mapboard.ui.components.MbCallout
import com.fshake.mapboard.ui.components.MbFloatSurface
import com.fshake.mapboard.ui.design.DesignDemo
import com.fshake.mapboard.ui.edit.AttributeEditorSheet
import com.fshake.mapboard.ui.edit.EditBar
import com.fshake.mapboard.ui.files.FilesPanel
import com.fshake.mapboard.ui.files.FilesViewModel
import com.fshake.mapboard.ui.layers.LayerPanel
import com.fshake.mapboard.ui.map.components.BOTTOM_BAR_HEIGHT
import com.fshake.mapboard.ui.map.components.BubblePositionStore
import com.fshake.mapboard.ui.map.components.MapBottomBar
import com.fshake.mapboard.ui.map.components.MapSideTools
import com.fshake.mapboard.ui.map.components.MapSurface
import com.fshake.mapboard.ui.settings.SettingsActivity
import com.fshake.mapboard.ui.map.components.ScaleBar
import com.fshake.mapboard.ui.map.components.ScaleBarScrim
import com.fshake.mapboard.ui.map.components.SelectionCard
import com.fshake.mapboard.ui.attribute.AttributeTablePanel
import com.fshake.mapboard.ui.attribute.AttributeTableViewModel
import com.fshake.mapboard.ui.attribute.QuerySheet
import com.fshake.mapboard.ui.project.ImportDialog
import com.fshake.mapboard.ui.project.PACKAGE_MIME_TYPES
import com.fshake.mapboard.ui.project.displayNameOf
import com.fshake.mapboard.ui.UNKNOWN_VALUE
import com.fshake.mapboard.ui.coordinateText
import com.fshake.mapboard.ui.measureAreaText
import com.fshake.mapboard.ui.measureLengthText
import com.fshake.mapboard.ui.resolve
import com.fshake.mapboard.ui.theme.MbSpacing
import com.fshake.mapboard.ui.track.TrackCalloutUi
import com.fshake.mapboard.ui.track.TrackDetailActivity
import com.fshake.mapboard.ui.track.TrackBubble
import com.fshake.mapboard.ui.track.TrackPanel
import com.fshake.mapboard.ui.track.rememberRecordingClock
import com.fshake.mapboard.ui.track.TrackViewModel
import com.fshake.mapboard.ui.track.formatTrackPointTime
import com.fshake.mapboard.ui.track.trackPointInfoRows
import com.fshake.mapboard.ui.trackDurationText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * 主地图页：地图 + 浮层按钮 + 底部抽屉（图层/底图）+ 摘要卡。
 *
 * 空工程时整屏换成导入引导；导入对话框不可取消（解包与替换是原子的）。
 * 有工程之后换包走左上角工程名菜单里的“导入地图包”。
 */
/** 当前 Activity 的稳定标识：Activity 重建会变，同一 Activity 内导航不变。 */
@Composable
private fun contextActivityToken(): Int = System.identityHashCode(LocalContext.current)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreen(
    modifier: Modifier = Modifier,
    /** 桌面快捷方式“开始轨迹”的请求序号：大于 0 就消费一次，走与“开始记录”按钮同一条门禁。 */
    startTrackRequest: Int = 0,
    /** 桌面快捷方式“停止轨迹”的请求序号。 */
    stopTrackRequest: Int = 0,
    /** 桌面快捷方式“继续上次”的请求序号。 */
    resumeTrackRequest: Int = 0,
    viewModel: MapViewModel = hiltViewModel(),
    /**
     * 属性表抽屉的 ViewModel。
     *
     * 与地图页同一个返回栈条目，所以抽屉关掉、去点地图、再打开时筛选与页码都还在
     * （A7 的 D12）。这也是“返回刚刚打开的属性表”能一键回到原处的原因。
     */
    attributeTable: AttributeTableViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val tableState by attributeTable.state.collectAsStateWithLifecycle()
    // Activity 重建（旋转、深浅色切换）时旧视图可能还没销毁，共用同一张 ArcGISMap 会在
    // 组合阶段抛 ObjectAlreadyOwnedException。换图必须赶在 MapView 组合之前，所以先问一次；
    // 同一个 Activity 内来回导航 token 不变，不会重建。
    //
    // 地图对象在这里**只取一次**，不在组合里订阅（2026-12-08 修“退出后立刻重进必崩”）：
    // 订阅意味着旧窗口那套组合也会收到刚刚重建的新地图，然后它就对着自己的 MapView 再
    // setMap 一次——同一张图被第二个 MapView 设置，就是 ObjectAlreadyOwnedException。
    // 每个组合只拿自己那一张，旧组合抱着旧图直到被销毁，所有权不会交叉。
    val activityToken = contextActivityToken()
    val map = remember(activityToken) { viewModel.prepareMapForActivity(activityToken) }
    // 叠加层与地图是同一条所有权规则：一套 GraphicsOverlay 只能挂在一个 MapView 上。
    // 取的动作本身就会整组换新，所以每个新组合（Activity 重建、离开再回来）拿到的都是自己的
    // 一套，不需要跟 activityToken 挂钩；remember 不带键：一次组合只取一次，重组不会把正在
    // 显示的那一套换掉（换了就等于轨迹线和量算图形凭空消失）。
    val overlays = remember { viewModel.takeOverlays() }
    val filesViewModel: FilesViewModel = hiltViewModel()
    val filesState by filesViewModel.state.collectAsStateWithLifecycle()
    val trackViewModel: TrackViewModel = hiltViewModel()
    val realTrackState by trackViewModel.state.collectAsStateWithLifecycle()
    // 设计演示（仅 debug）：用固定数据替换轨迹状态，好在地图上评审横幅/抽屉/气泡，
    // 不必先造一条真轨迹。开关由 MainActivity 从 adb extra 打开。
    val demo = DesignDemo.enabled.value
    val trackState = if (demo) DesignDemo.state(DesignDemo.recording.value) else realTrackState
    // 记录用时每秒走一次（A7 的 D1）：库里的用时只在落点时更新，GPS 停更就会冻住。
    // 气泡与底栏共用这一个值，两处数字才不会各走各的。
    val recordingSession = (trackState.session as? TrackSessionState.Recording)?.session
    val recordDuration = rememberRecordingClock(
        recording = trackState.recording,
        statsDurationMillis = trackState.stats?.durationMillis ?: 0L,
        startedAtUtc = recordingSession?.startedAtUtc,
    )
    val measureState by viewModel.measure.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // 后台定位：“仅在使用时”时记录会在锁屏后被系统掐断（澎湃OS 白皮书 §4.8.3.4.2 拦截网），
    // 所以开始记录之前要先争取“始终允许”。两个状态：
    // - backgroundAsked：这次界面状态里已经为它拉起过一次系统框
    //   （rememberSaveable 会随 Activity 状态恢复，旋转/重建不重问）；
    // - showBackgroundNotice：系统没给（原生 Android 11+ 不会弹框），改用说明 + 去设置。
    var backgroundAsked by rememberSaveable { mutableStateOf(false) }
    var showBackgroundNotice by rememberSaveable { mutableStateOf(false) }
    // 窗口尺寸用 LocalWindowInfo 而不是 Configuration.screenWidthDp/HeightDp：
    // 后者在 targetSdk 34+ 把系统栏也算进“屏幕”，分屏/手势导航时与 Compose 真正拿到的
    // 区域对不上，lint 也直接判错（ConfigurationScreenWidthHeight）。这里统一换算成 dp。
    val density = LocalDensity.current
    val windowSizePx = LocalWindowInfo.current.containerSize
    val windowWidth = with(density) { windowSizePx.width.toDp() }
    val windowHeight = with(density) { windowSizePx.height.toDp() }
    val windowWidthDp = windowWidth.value.roundToInt()
    val windowHeightDp = windowHeight.value.roundToInt()
    // 手机竖屏：功能栏贴底通栏；平板/横屏：右下角胶囊。地图操作（放大/缩小/定位）始终在右下。
    val useBottomBar = MapLayout.useBottomBar(windowWidthDp, windowHeightDp)
    // 地图底图偏深 → 一律白色状态栏图标。无工程也直接进地图（D5），
    // 浅色空状态已经没有了，不能再按“没有工程”去挑深色图标
    SystemBarIcons(lightIcons = false)
    // 点轨迹的气泡：真实路径由 TrackViewModel 持有（要走仓储查那个点），演示模式用假点
    var demoCallout by remember { mutableStateOf<TrackCalloutUi?>(null) }
    // 记录气泡：位置按比例持久化（横竖屏换算后仍在屏内），关掉后由底栏“轨迹”按钮指示
    val bubbleStore = remember { BubblePositionStore(context) }
    // 默认落在状态栏下方：贴屏幕顶会被状态栏图标（网速/电池）压住
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    // 底栏的“真实高度”= 内容高 + 手势条/导航条内边距：只减 BOTTOM_BAR_HEIGHT 会差出一个导航条，
    // 气泡正好压进底栏上沿（2026-12-05 复核实测踩到）
    val navigationBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomBarReserve = if (useBottomBar) BOTTOM_BAR_HEIGHT + navigationBottom else 0.dp
    // 气泡能落的最小/最大 y：上不压状态栏，下不进底栏（关闭叉在右上都点不到）
    val bubbleMinY = statusBarTop + 8.dp
    val bubbleMaxY = (windowHeight - BUBBLE_RESTORE_RESERVE_DP.dp).coerceAtLeast(bubbleMinY)
    var bubbleOffset by remember {
        mutableStateOf(
            bubbleStore.load()?.let { (ratioX, ratioY) ->
                // 旧位置可能落在状态栏里（首版默认 y=40dp 被存了下来），加载时夹回安全区。
                // x 的上界按卡片真实宽度留：只留 80dp 的话，横屏拖到右缘存下的比例换回竖屏后
                // 会把卡片右半截（含右上角关闭叉）推到屏外
                DpOffset(
                    x = (windowWidth * ratioX)
                        .coerceIn(0.dp, (windowWidth - BUBBLE_WIDTH_DP).coerceAtLeast(0.dp)),
                    y = (windowHeight * ratioY).coerceIn(bubbleMinY, bubbleMaxY),
                )
            } ?: DpOffset(
                x = (windowWidthDp - BUBBLE_WIDTH_DP.value.toInt() - 16).coerceAtLeast(8).dp,
                y = statusBarTop + 8.dp,
            ),
        )
    }
    var bubbleClosed by rememberSaveable { mutableStateOf(false) }
    // 拖动停下 500ms 再落盘，避免拖动过程中每帧写一次 SharedPreferences
    LaunchedEffect(bubbleOffset) {
        delay(500)
        bubbleStore.save(
            bubbleOffset.x.value / windowWidthDp,
            bubbleOffset.y.value / windowHeightDp,
        )
    }
    // 记录结束（停止/超时/出错）后，下一次开始记录要重新显示气泡
    LaunchedEffect(trackState.recording) {
        if (!trackState.recording) {
            bubbleClosed = false
        }
    }
    val zoomNoLayersText = stringResource(R.string.map_zoom_no_layers)
    val editHintEditText = stringResource(R.string.edit_hint_finish_edit)
    val editHintMeasureText = stringResource(R.string.edit_hint_finish_measure)
    val undoActionLabel = stringResource(R.string.edit_message_undo)
    val redoActionLabel = stringResource(R.string.edit_message_redo)
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var showLayers by remember { mutableStateOf(false) }
    var showFiles by remember { mutableStateOf(false) }
    var showTrack by remember { mutableStateOf(false) }
    var showZoomTargets by remember { mutableStateOf(false) }
    var showLocateMenu by remember { mutableStateOf(false) }
    var showMeasureMenu by remember { mutableStateOf(false) }
    var showDrawLayers by remember { mutableStateOf(false) }
    // 删除图层要先确认（不可恢复）：这里只记“待确认的那一层”，真正删除在确认框里发起
    var deleteCandidate by remember { mutableStateOf<LayerEntry?>(null) }
    // 导出走系统文件选择器：先在面板里记下要导出哪一条，选择器回来了再带 uri 调 VM。
    // 必须可保存：系统文件选择器期间 Activity 可能被重建（旋转、分屏改尺寸），用 remember
    // 会在新组合里读到 null，于是“既没导出也没提示”，用户以为保存成功了。
    var pendingExportId by rememberSaveable { mutableStateOf<Long?>(null) }
    // 蓝点、精度圈、朝向都由 Esri 的 LocationDisplay 画；数据源在 :data 里桥接我们自己的
    // 定位采样流（见 MapRepositoryImpl）。熄屏时数据源不会自己停，只是地图渲染暂停、
    // 蓝点停在旧位置；亮屏后由下面的 ON_RESUME 显式重启数据源（refreshLocationDisplay）
    val locationDisplay = rememberLocationDisplay { }
    // 编辑器与地图视图同生命周期：Compose 建、MapView 挂、:data 持有会话。
    // 视图销毁时要显式断开：数据层只持有句柄，不该让一个已死的编辑器继续活着。
    val geometryEditor = remember { GeometryEditor() }
    // 这个视图的编号，由 attachProxy 回执。旧窗口的视图可能在新视图挂好之后才销毁
    // （退出后立刻重进就是“新 Activity 先组合、旧 Activity 后销毁”），销毁时凭编号认领，
    // 才不会把新视图刚接上的代理、定位、编辑器一起拆掉。
    var viewEpoch by remember { mutableStateOf<Int?>(null) }
    DisposableEffect(geometryEditor) {
        onDispose {
            viewModel.detachGeometryEditor(geometryEditor)
            viewEpoch?.let { viewModel.onViewDetached(it) }
        }
    }
    // 从文件通道导入成功后自动打开图层面板：换完包最想看的就是新工程有哪些层
    var openLayersAfterImport by remember { mutableStateOf(false) }
    // 抽屉内容的高度上限：不设上限时内容比屏幕高，列表滚不动、抽屉里的提示也会掉到屏幕外。
    // 高度取窗口高度的 90%（[windowHeight] 已按 LocalWindowInfo 算好，理由见上方）。
    val sheetMaxHeight = windowHeight * 0.9f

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
        filesViewModel.markNotificationAsked()
        if (granted) {
            filesViewModel.onNotificationGranted()
        } else {
            filesViewModel.onNotificationDenied()
        }
        filesViewModel.startFtp()
    }

    // 轨迹：FINE 才是“能记录”的判据（只有大致位置时 GPS 是模糊的，记了也是废点）
    // 继续记录（续记未结束会话）走的是同一道门禁：少了它，权限被撤之后点“继续”会建出一个
    // 永远没有点的“记录中”会话，还起着一个 location 前台服务。
    // 同样必须可保存：点“继续上次”→ 拉起权限框 → 用户旋转设备 → 结果回调落在新组合里。
    // 用 remember 会读到 false，把“续记”退化成“开新记录”，库里于是多出一条 recording 会话。
    var pendingResume by rememberSaveable { mutableStateOf(false) }
    // 用户刚从“去设置”那一趟回来：ON_RESUME 时要重查一次权限（§6.2）。
    // 必须可保存：跳设置期间 Activity 可能被重建。
    var awaitingPermissionReturn by rememberSaveable { mutableStateOf(false) }
    // 续记还有两条入口（未结束会话的“继续记录”、历史轨迹的“接着记”）点名了会话 id，
    // 它们与面板上的“继续”走同一道门禁：权限没到位就不该进 Recording。
    var pendingTrackResumeId by rememberSaveable { mutableStateOf<Long?>(null) }
    // 真正把记录拉起来的唯一出口：新记录、续记未结束、接着记某条历史，三条路都汇到这里。
    val startOrResume: () -> Unit = {
        val resumeId = pendingTrackResumeId
        pendingTrackResumeId = null
        when {
            resumeId != null -> trackViewModel.resumeTrack(resumeId)
            pendingResume -> trackViewModel.resume()
            else -> trackViewModel.start()
        }
    }
    // 后台定位：单独申请一次。顺序按系统要求——前台已授之后才能申请后台。
    // 三种设备走同一条路：MIUI 会弹带“始终允许”的框（用户实测），Android 10 弹标准框，
    // 原生 Android 11+ 不弹、立刻返回拒绝；拿不到就退回下面的“说明 + 去设置”。
    val backgroundLocationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!granted) {
            showBackgroundNotice = true
        }
    }
    // 记录前先开记录、再争取后台定位：开记录是用户点那一下的目的，不能被“要不要授权”卡住
    // ——系统框挂在那儿时用户切走应用，这次点击就白点了。
    // 只申请一次：这个标记是 rememberSaveable，会随 Activity 状态一起恢复，旋转/重建不重问。
    val beginRecording: () -> Unit = {
        startOrResume()
        if (!backgroundAsked &&
            TrackPermissions.backgroundState(context) == BackgroundLocationState.WHILE_IN_USE &&
            // ACCESS_BACKGROUND_LOCATION 是 API 29 才有的常量；这行让 lint 的 InlinedApi
            // 检查看得见（实测 0 warning），删掉它 lint 会报
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        ) {
            backgroundAsked = true
            backgroundLocationPermission.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
    }
    // 通知权限只影响“有没有常驻通知”，被拒也照常开始记录，但要告诉用户看不到通知（§7 E9）。
    // 先声明它：FINE 的回调里要接着申请通知权限
    val trackNotificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!granted) {
            trackViewModel.onNotificationDenied()
        }
        // 通知之后还有后台定位这一步：统一由 beginRecording 决定去向
        beginRecording()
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
            } else {
                beginRecording()
            }
        } else {
            // 这里不清 pendingTrackResumeId：E1 的“去设置”会让用户回来重试，
            // ON_RESUME 重试时还要用这个 id（复核指出：在中间态清会把“接着记”退化成 resume）
            trackViewModel.onLocationPermissionDenied()
        }
    }
    // 轨迹：从系统文件管理器挑一个 GPX 进来（导入后成为一条普通的历史轨迹）
    val trackGpxPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            showTrack = false
            trackViewModel.importGpx(uri.toString())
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
    // 每个入口把自己“要启动什么”一次说清：新记录与“续未结束会话”传 null，
    // “接着记某条历史”传会话 id。这样状态里不会残留上一次的 id——它只在本次请求期间有效，
    // 权限链上的任何回调（含跳设置回来的重试）读到的都是同一份。
    val requestStart: (Boolean, Long?) -> Unit = { isResume, resumeTrackId ->
        pendingResume = isResume
        pendingTrackResumeId = resumeTrackId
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

            // 后台定位（能要就要）与开始记录都在这一处收口
            else -> beginRecording()
        }
    }
    val startRecording: () -> Unit = { requestStart(false, null) }
    // 演示模式下“开始/停止”只切换演示状态，不碰真实仓储（否则会真的建会话、起前台服务）
    val startTrack: () -> Unit = if (demo) ({ DesignDemo.recording.value = true }) else startRecording
    val stopTrack: () -> Unit = if (demo) ({ DesignDemo.recording.value = false }) else trackViewModel::stop
    // 桌面快捷方式的请求只在“序号变大”时消费一次。不能写成 `> 0`：地图页会离开组合
    // （去诊断页再返回、切到设置再回来），LaunchedEffect 会重新执行，把上一次的动作重放一遍
    // ——停过一次记录之后再开一条新记录，回到地图会被再停一次。
    // 用 rememberSaveable 记住已消费到的序号，返回时状态随导航栈恢复。
    var handledStartRequest by rememberSaveable { mutableStateOf(0) }
    var handledStopRequest by rememberSaveable { mutableStateOf(0) }
    var handledResumeRequest by rememberSaveable { mutableStateOf(0) }
    LaunchedEffect(startTrackRequest) {
        if (startTrackRequest > handledStartRequest) {
            handledStartRequest = startTrackRequest
            startTrack()
        }
    }
    // “停止轨迹”“继续上次”同理：都汇到与抽屉按钮相同的那一条路径上，
    // 续记一样要过定位/通知权限门禁（requestStart 的 isResume 分支）
    LaunchedEffect(stopTrackRequest) {
        if (stopTrackRequest > handledStopRequest) {
            handledStopRequest = stopTrackRequest
            stopTrack()
        }
    }
    LaunchedEffect(resumeTrackRequest) {
        if (resumeTrackRequest > handledResumeRequest) {
            handledResumeRequest = resumeTrackRequest
            if (demo) {
                DesignDemo.recording.value = true
            } else {
                requestStart(true, null)
            }
        }
    }
    // 详情页是独立 Activity（用户 2026-12-07 裁决）：走系统任务栈。返回时地图页通常不重建
    // （只是 onPause/onResume），系统回收了进程才会重读工程。
    val openDetail: (Long) -> Unit = { id ->
        context.startActivity(TrackDetailActivity.intent(context, id))
    }
    // 用“去过设置”的一次性标志而不是无条件重查：权限框自己的 onResume 也会走到这里，
    // 无条件重查会在用户点“拒绝”之后立刻再弹一次，变成死循环。
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        // 熄屏或切后台时地图渲染暂停过，蓝点会停在离开时的位置；重拉一次数据源，
        // 桥重放最后一颗采样，蓝点立刻回到当前位置（2026-12-09 小米14 实测的“蓝点停在 4 km”）
        viewModel.refreshLocationDisplay(recording = trackState.recording)
        if (awaitingPermissionReturn) {
            awaitingPermissionReturn = false
            if (TrackPermissions.hasFineLocation(context)) {
                requestStart(pendingResume, pendingTrackResumeId)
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

    // 分享：仓储把 GPX 变成 content:// uri，这里发系统分享面板。发完立刻清状态，
    // 否则每次重组都会再弹一次面板。
    val shareFile = trackState.shareFile
    val shareTitle = stringResource(R.string.track_action_share)
    LaunchedEffect(shareFile) {
        if (shareFile == null) {
            return@LaunchedEffect
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = shareFile.mimeType
            putExtra(Intent.EXTRA_STREAM, shareFile.uri.toUri())
            putExtra(Intent.EXTRA_SUBJECT, shareFile.fileName)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, shareTitle))
        trackViewModel.clearShare()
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

    // 属性表的「定位」是同页抽屉里的事：不再经过导航与 savedStateHandle 传参，
    // 选中与摘要卡由 MapViewModel 直接落地（A7 的 D12）。

    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { viewModel.saveState() }

    // 文案在组合里解析：ViewModel 只给资源 id，不碰 Context
    val messageText = state.message?.resolve()
    val unavailableText = state.unavailableNotice?.resolve()
    LaunchedEffect(state.message, showLayers) {
        // 图层面板开着时由面板自己的 SnackbarHost 显示（见下面 showLayers 分支）：
        // 面板是独立 Dialog 窗口，主页面这条会被整条盖住
        if (showLayers) {
            return@LaunchedEffect
        }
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
    // 查询请求本身失败：给一条带“重试”的提示。与“没有符合条件的要素”分开——
    // 后者重试也没用，前者重填条件也修不好。
    // 必须等属性表抽屉关掉再弹：抽屉是独立 Dialog 窗口，会把它整条盖住，
    // 而提示条一返回就清 flag，盖住的那几秒等于消息丢了
    val queryFailedText = stringResource(R.string.query_failed)
    val queryRetryText = stringResource(R.string.query_retry)
    LaunchedEffect(state.queryFailed, tableState.visible) {
        if (!state.queryFailed || tableState.visible) {
            return@LaunchedEffect
        }
        val result = snackbar.showSnackbar(
            message = queryFailedText,
            actionLabel = queryRetryText,
            duration = SnackbarDuration.Long,
        )
        viewModel.dismissQueryFailure()
        if (result == SnackbarResult.ActionPerformed) {
            viewModel.retryQuery()
        }
    }

    // 落库后的撤销/重做：Snackbar 上的按钮就是唯一入口（不放常驻按钮，免得界面变重）
    val undoText = state.undoHint?.message?.resolve()
    LaunchedEffect(state.undoHint?.token) {
        val hint = state.undoHint ?: return@LaunchedEffect
        val result = snackbar.showSnackbar(
            message = undoText.orEmpty(),
            actionLabel = if (hint.action == UndoAction.UNDO) undoActionLabel else redoActionLabel,
            withDismissAction = false,
            // 带动作的 Snackbar 默认是 Indefinite（Material3 的约定），不显式给时长就会一直挂着；
            // 用 Short（约 4 秒）而不是 Long：用户反馈“已保存”条挂太久，挡着地图（2026-12-06）
            duration = SnackbarDuration.Short,
        )
        if (result == SnackbarResult.ActionPerformed) {
            if (hint.action == UndoAction.UNDO) viewModel.undo() else viewModel.redo()
        }
    }

    // D11：进地图页就问一次“上次记录没结束，要不要接着记”
    LaunchedEffect(Unit) {
        if (!demo) {
            trackViewModel.promptLeftoverAtStartup()
        }
    }
    val leftoverPrompt = trackState.leftover
    // 后台定位没给“始终允许”：说清后果，并把人送到能改的地方。Android 11 起不允许为
    // 后台定位弹运行时框，只能去应用详情页里把“位置信息”改成“始终允许”。
    // 两个条件都是为了不撒谎：必须真的在记录（启动失败时它还没开始），且没有错误框同时挂着
    // （定位总开关关着时 start() 会立刻失败，两个对话框叠在一起只会互相打脸）。
    if (showBackgroundNotice && trackState.recording && trackState.error == null) {
        AlertDialog(
            onDismissRequest = { showBackgroundNotice = false },
            title = { Text(stringResource(R.string.track_background_title)) },
            text = { Text(stringResource(R.string.track_background_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showBackgroundNotice = false
                        TrackPermissions.openAppSettings(context)
                    },
                ) {
                    Text(stringResource(R.string.track_action_open_settings))
                }
            },
            dismissButton = {
                TextButton(onClick = { showBackgroundNotice = false }) {
                    Text(stringResource(R.string.action_close))
                }
            },
        )
    }
    if (!demo && trackState.leftoverPrompt && leftoverPrompt != null) {
        AlertDialog(
            onDismissRequest = trackViewModel::dismissLeftoverPrompt,
            title = { Text(stringResource(R.string.track_leftover_title)) },
            text = {
                val km = (leftoverPrompt.distanceMeters / 1000.0)
                Text(
                    stringResource(
                        R.string.track_leftover_body,
                        String.format(java.util.Locale.US, "%.2f km", km),
                        leftoverPrompt.pointCount,
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        trackViewModel.dismissLeftoverPrompt()
                        // 与面板上的“继续”同一条门禁：先过权限，再续记这条会话
                        requestStart(true, leftoverPrompt.id)
                    },
                ) {
                    Text(stringResource(R.string.track_leftover_resume))
                }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            trackViewModel.dismissLeftoverPrompt()
                            trackViewModel.finishLeftover()
                        },
                    ) {
                        Text(stringResource(R.string.track_leftover_finish))
                    }
                    TextButton(onClick = trackViewModel::dismissLeftoverPrompt) {
                        Text(stringResource(R.string.track_leftover_later))
                    }
                }
            },
        )
    }

    // 编辑中按返回 = 取消编辑；NavHost 与“双击退出”都不能抢这一层
    // 与原版（MAUI MainActivity.OnBackPressed）一致：编辑中按返回 = 直接取消编辑并退出
    androidx.activity.compose.BackHandler(enabled = state.editing.active) {
        viewModel.cancelEdit()
    }

    // 选中要素时按返回：先取消选中（与桌面端一致），不退出应用、也不触发双击退出
    androidx.activity.compose.BackHandler(enabled = !state.editing.active && state.selection != null) {
        viewModel.clearSelection()
    }

    Box(modifier = modifier.fillMaxSize()) {
        when {
            // 无工程也直接进地图（A7 的 D5）：底图、蓝点、轨迹都不依赖工程包，
            // 只有图层列表依赖它。这里不再判 `hasProject`，导入入口仍在底栏「文件」里。
            !state.loading -> {
                MapSurface(
                    arcGISMap = map,
                    canRotate = state.settings.canRotate,
                    locationDisplay = locationDisplay,
                    geometryEditor = geometryEditor,
                    graphicsOverlays = overlays,
                    onReady = { proxy ->
                        // 密度一起交进去：屏幕坐标是像素，轨迹命中容差要按“视觉 10dp”换算
                        viewEpoch = viewModel.attachProxy(proxy, density.density)
                        // 编辑器要在 MapView 就绪之后才挂，否则它接管不到手势
                        viewModel.attachGeometryEditor(geometryEditor)
                        // 地图视图就绪后再接定位源：dataSource 一设上，蓝点就开始跟采样走
                        viewModel.attachLocationDisplay(locationDisplay)
                    },
                    onExtent = viewModel::onExtentChanged,
                    onScale = viewModel::onScaleChanged,
                    onUnitsPerDip = viewModel::onUnitsPerDipChanged,
                    onRotation = viewModel::onRotationChanged,
                    onTap = onTap@{ x, y ->
                        // 编辑中所有点击都归编辑器：识别要素、弹轨迹气泡都会打断加顶点
                        if (state.editing.active) {
                            return@onTap
                        }
                        Timber.i("地图点击：x=%s y=%s demo=%s", x, y, demo)
                        if (measureState != null) {
                            // 测量模式下每次点击都是“加一个量算点”，不再识别要素/轨迹
                            viewModel.addMeasurePoint(x, y)
                        } else if (demo) {
                            demoCallout = TrackCalloutUi(DesignDemo.pointInfo())
                        } else {
                            // 先看有没有点到轨迹线：命中就弹气泡，没命中才继续做要素识别。
                            // 顺序反了的话，轨迹被压在图层的面要素下面时永远点不到轨迹点。
                            trackViewModel.dismissCallout()
                            scope.launch {
                                val hit = viewModel.identifyTrack(x, y)
                                if (hit != null) {
                                    trackViewModel.showPointInfo(
                                        trackId = hit.trackId,
                                        pointIndex = hit.pointIndex,
                                    )
                                } else {
                                    viewModel.onTap(x, y)
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                // 比例尺压在地图左下角（纯裁剪版，无窄条遮挡）；手机上让到底栏上方。
                // 设置里可以整块关掉（用户 2026-12-07 要求）：默认开，关掉时连底板一起不画
                if (state.settings.showScaleBar) {
                    ScaleBarScrim(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .safeDrawingPadding()
                            .padding(
                                start = MbSpacing.md,
                                bottom = if (useBottomBar) BOTTOM_BAR_HEIGHT + MbSpacing.sm else MbSpacing.lg,
                            ),
                    ) {
                        ScaleBar(
                            unitsPerDip = state.snapshot.unitsPerDip,
                            scale = state.snapshot.scale,
                        )
                    }
                }
                // 量算结果：浮在地图上方中间，点一下“测量”结束就消失
                measureState?.let { measure ->
                    MeasureCard(
                        measure = measure,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .safeDrawingPadding()
                            .padding(top = MbSpacing.md),
                    )
                }
                // 右侧只留三个地图操作，靠右下（让出底部功能栏）
                MapSideTools(
                    onZoomIn = { viewModel.zoomBy(3.0) },
                    onZoomInFast = { viewModel.zoomBy(10.0) },
                    onZoomOut = { viewModel.zoomBy(1.0 / 3.0) },
                    onZoomOutFast = { viewModel.zoomBy(1.0 / 10.0) },
                    onLocate = viewModel::locate,
                    onLocateLongClick = { showLocateMenu = true },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .safeDrawingPadding()
                        .padding(
                            end = MbSpacing.md,
                            // 底栏 + 32dp（比原来多 16dp）：用户 2026-12-06 反馈三个按钮太贴底
                            bottom = if (useBottomBar) {
                                BOTTOM_BAR_HEIGHT + MbSpacing.xl + MbSpacing.md
                            } else {
                                FLOATING_BAR_HEIGHT + MbSpacing.xl
                            },
                        ),
                )
                // 编辑条：绘制/编辑时唯一的操作入口，压在地图顶端（底部留给手势）
                if (state.editing.active) {
                    EditBar(
                        editing = state.editing,
                        sessionCanUndo = state.editing.canUndo,
                        sessionCanRedo = state.editing.canRedo,
                        onUndo = viewModel::undoDraft,
                        onRedo = viewModel::redoDraft,
                        onDeleteElement = viewModel::deleteSelectedElement,
                        onAddPart = viewModel::addPart,
                        onAttributes = viewModel::openSessionAttributes,
                        onSave = viewModel::saveEdit,
                        // 与原版一致：取消就是直接丢弃并退出，不弹二次确认
                        onCancel = viewModel::cancelEdit,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .safeDrawingPadding()
                            .padding(horizontal = MbSpacing.md, vertical = MbSpacing.sm),
                    )
                }
                state.selection?.let { selection ->
                    SelectionCard(
                        selection = selection,
                        onOpenAttributes = viewModel::openSelectedAttributes,
                        onEditGeometry = {
                            viewModel.startEditGeometry(selection.layerId, selection.objectId)
                        },
                        onDelete = viewModel::deleteSelectedFeature,
                        onClose = viewModel::clearSelection,
                        // 属性表是抽屉：点它回到上次那份筛选与页码（定位就是从那里出来的）
                        onOpenAttributeTable = {
                            val name = state.layers
                                .firstOrNull { it.id.value == selection.layerId }
                                ?.displayName
                                .orEmpty()
                            attributeTable.open(selection.layerId, name)
                        },
                        modifier = Modifier
                            // 摘要卡放顶部（用户 2026-12-06 要求）：底部要留给功能栏与测量结果，
                            // 放上面也不挡手指正点的那个要素
                            .align(Alignment.TopCenter)
                            .safeDrawingPadding()
                            .padding(top = MbSpacing.sm),
                    )
                }
                // 记录气泡：数字只来自记录中的实时统计（A13 之后 `stats` 只在记录期间有意义）。
                // 可拖动、可关闭；关掉后由底栏“轨迹”按钮的绿点与用时接替指示。
                if (trackState.recording && !bubbleClosed) {
                    TrackBubble(
                        stats = trackState.stats,
                        durationMillis = recordDuration,
                        speedUnit = trackState.speedUnit,
                        offset = bubbleOffset,
                        onOffsetChange = { bubbleOffset = it },
                        onClose = { bubbleClosed = true },
                        modifier = Modifier.align(Alignment.TopStart),
                        // 不让气泡被拖到底栏下面（底栏后面的关闭叉点不到）
                        bottomReserve = bottomBarReserve,
                    )
                }
                // 底部功能栏：手机通栏、平板右下胶囊。导入也从这里进（不再有工程名菜单）。
                MapBottomBar(
                    recording = trackState.recording,
                    recordDuration = recordDuration?.let { trackDurationText(it) },
                    floating = !useBottomBar,
                    measuring = measureState != null,
                    // 绘制入口：测量中、编辑中都不该另起一摊，先说清楚要先结束什么
                    onDraw = {
                        when {
                            measureState != null -> scope.launch {
                                snackbar.showSnackbar(editHintMeasureText)
                            }

                            state.editing.active -> scope.launch {
                                snackbar.showSnackbar(editHintEditText)
                            }

                            else -> showDrawLayers = true
                        }
                    },
                    // 编辑中不整条压暗：按下要有提示，压暗后连“为什么点不动”都看不到
                    onMeasure = {
                        if (state.editing.active) {
                            scope.launch { snackbar.showSnackbar(editHintEditText) }
                        } else if (measureState == null) {
                            showMeasureMenu = true
                        } else {
                            viewModel.stopMeasure()
                        }
                    },
                    onFiles = {
                        if (state.editing.active) {
                            scope.launch { snackbar.showSnackbar(editHintEditText) }
                        } else {
                            showFiles = true
                        }
                    },
                    onLayers = {
                        if (state.editing.active) {
                            scope.launch { snackbar.showSnackbar(editHintEditText) }
                        } else {
                            showLayers = true
                        }
                    },
                    onTrack = {
                        if (state.editing.active) {
                            scope.launch { snackbar.showSnackbar(editHintEditText) }
                        } else {
                            // 抽屉与气泡抢同一块屏幕：打开抽屉就把气泡收掉
                            if (!demo) trackViewModel.dismissCallout()
                            showTrack = true
                        }
                    },
                    // 原版点这个按钮会列出可缩放目标让用户选，不是“缩放到当前选中图层”
                    onZoomToLayer = {
                        when {
                            state.editing.active -> scope.launch {
                                snackbar.showSnackbar(editHintEditText)
                            }

                            state.layers.isEmpty() -> scope.launch {
                                snackbar.showSnackbar(zoomNoLayersText)
                            }

                            else -> showZoomTargets = true
                        }
                    },
                    onSettings = {
                        if (state.editing.active) {
                            scope.launch { snackbar.showSnackbar(editHintEditText) }
                        } else {
                            // 设置页是独立 Activity（用户 2026-12-07 要求）：地图页留在组合里，
                            // 返回时不用重读工程、重搭图层；滚动与返回键交给系统
                            context.startActivity(SettingsActivity.intent(context))
                        }
                    },
                    modifier = if (useBottomBar) {
                        Modifier.align(Alignment.BottomCenter)
                    } else {
                        Modifier
                            .align(Alignment.BottomEnd)
                            .safeDrawingPadding()
                            .padding(end = MbSpacing.md, bottom = MbSpacing.md)
                    },
                )
                // 点轨迹的气泡：真实路径读 TrackViewModel 的 callout；演示模式用假点
                val callout = if (demo) demoCallout else trackState.callout
                // 卡片位置由用户拖动决定，不再跟地图走（用户 2026-12-06 明确要求：
                // 每次视点变化重算位置看着卡，且卡片会在屏幕上乱跑）。默认停在左上角，
                // “到底指哪一颗点”交给地图上的绿色圆环标志回答。
                var calloutX by rememberSaveable { mutableStateOf(16f) }
                var calloutY by rememberSaveable { mutableStateOf(96f) }
                var calloutCardSize by remember { mutableStateOf(IntSize.Zero) }
                callout?.let { active ->
                    val cardWidthDp = with(density) { calloutCardSize.width.toDp() }
                    val cardHeightDp = with(density) { calloutCardSize.height.toDp() }
                    val maxLeft = (windowWidthDp - cardWidthDp.value).coerceAtLeast(0f).dp
                    // 上让开状态栏、下让开底栏：应用是 enableEdgeToEdge，windowHeightDp 含系统栏，
                    // 只减 BOTTOM_BAR_HEIGHT 会压进底栏上沿一个导航条的高度（与记录气泡同一口径）
                    val minTop = statusBarTop + 8.dp
                    val bottomReserve = if (useBottomBar) bottomBarReserve else navigationBottom
                    val maxTop = (windowHeightDp - cardHeightDp.value - bottomReserve.value)
                        .coerceAtLeast(minTop.value)
                        .dp
                    // 拖动读最新边界：`pointerInput(Unit)` 的块只在首次组合时捕获变量，
                    // 旋转或卡片变高之后沿用它会把卡片锁在错误位置
                    val bounds by rememberUpdatedState(
                        CalloutBounds(minX = 0.dp, maxX = maxLeft, minY = minTop, maxY = maxTop),
                    )
                    MbCallout(
                        title = formatTrackPointTime(active.info.timeUtc),
                        rows = trackPointInfoRows(active.info, trackState.speedUnit),
                        onClose = {
                            if (demo) demoCallout = null else trackViewModel.dismissCallout()
                        },
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            // 位置来自 State（拖动会改它），必须用 lambda 版 offset：
                            // 传值版会在每次拖动时重建整个 Modifier 链（lint 的 UseOfNonLambdaOffsetOverload）
                            .offset {
                                IntOffset(
                                    calloutX.dp.coerceIn(bounds.minX, bounds.maxX).roundToPx(),
                                    calloutY.dp.coerceIn(bounds.minY, bounds.maxY).roundToPx(),
                                )
                            }
                            .onGloballyPositioned { coordinates -> calloutCardSize = coordinates.size }
                            .pointerInput(Unit) {
                                detectDragGestures { change, dragAmount ->
                                    change.consume()
                                    val dx = with(density) { dragAmount.x.toDp() }
                                    val dy = with(density) { dragAmount.y.toDp() }
                                    // 以**夹取后**的位置为基准：状态值可能是旋转前留下的、超出当前
                                    // 边界的值，直接拿它累加会出现“怎么拖都不动”的死区
                                    calloutX = (calloutX.dp.coerceIn(bounds.minX, bounds.maxX) + dx)
                                        .coerceIn(bounds.minX, bounds.maxX)
                                        .value
                                    calloutY = (calloutY.dp.coerceIn(bounds.minY, bounds.maxY) + dy)
                                        .coerceIn(bounds.minY, bounds.maxY)
                                        .value
                                }
                            },
                    )
                }
            }

            state.loading -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }
        }

        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .safeDrawingPadding()
                // 让开底部功能栏：否则提示条会被底栏压住
                .padding(bottom = if (useBottomBar) BOTTOM_BAR_HEIGHT else 0.dp),
        )
    }

    if (showLayers) {
        // 必须直接全展开：半展开时面板只有半屏高，而内容（27 层）比面板高，
        // 第 14 行之后和面板里的提示都会落到屏幕外且滚不到——A3-1 的根因就在这
        val sheetState = rememberMapBoardSheetState()
        // 面板是独立 Dialog 窗口（M3 1.4 的 ModalBottomSheet），
        // 提示必须由面板自己的 SnackbarHost 显示，否则会被面板整条盖住
        val sheetSnackbar = remember { SnackbarHostState() }
        // 删除图层是一次“留在面板里继续操作”的动作，它的成败提示必须在这里显示：
        // 主页面那条 Snackbar 会被面板整条盖住，用户只能靠“列表少一行”猜结果
        val layerMessage = state.message?.resolve()
        LaunchedEffect(state.message) {
            layerMessage?.let {
                sheetSnackbar.showSnackbar(it)
                viewModel.dismissMessage()
            }
        }
        MapBoardSheet(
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
                        attributeTable.open(layer.id.value, layer.displayName)
                    },
                    // 查询要素：先收抽屉，再弹条件抽屉；应用后结果清单就是属性表
                    onQuery = { layer ->
                        showLayers = false
                        viewModel.startQuery(layer)
                    },
                    onDelete = { layer -> deleteCandidate = layer },
                    // 长按拖动重排：松手时提交一次，顺序写回 layers.json
                    onMove = viewModel::moveLayer,
                    onMoveGroup = { layer, group -> viewModel.setLayerGroup(layer.id, group) },
                    onSetColor = { layer, argb -> viewModel.setLayerColor(layer.id, argb) },
                    onSetLabels = { layer, enabled, field, size ->
                        viewModel.setLayerLabels(layer.id, enabled, field, size)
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

    if (showFiles) {
        val sheetState = rememberMapBoardSheetState()
        val sheetSnackbar = remember { SnackbarHostState() }
        val filesMessage = filesState.message?.resolve()
        LaunchedEffect(filesState.message) {
            filesMessage?.let {
                sheetSnackbar.showSnackbar(it)
                filesViewModel.dismissMessage()
            }
        }
        // 每次打开都重读一次：地址会随 Wi-Fi/热点切换变化，文件列表也可能刚被上传过；
        // 通知权限状态同理（用户可能刚从系统设置里打开它）。常驻提示只在“问过且仍被拒”时显示。
        LaunchedEffect(Unit) {
            filesViewModel.onOpened(
                !FtpPermissions.hasNotificationPermission(context) &&
                    filesViewModel.hasAskedNotificationPermission(),
            )
        }
        // 关掉抽屉就停掉 1.5 s 轮询，别在后台一直列目录
        DisposableEffect(Unit) { onDispose { filesViewModel.onClosed() } }
        MapBoardSheet(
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
                        // 问过就不再问：被拒之后系统本来也不再弹，主动跳过省掉一次无意义的往返。
                        // 版本判断写在这里是为了让 lint 看得见 API 33 的门禁（判断本身在
                        // shouldAskNotificationPermission 里也有一份）。
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            filesViewModel.shouldAskNotificationPermission()
                        ) {
                            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            filesViewModel.startFtp()
                        }
                    },
                    onStopFtp = filesViewModel::stopFtp,
                    onSelectDirectory = filesViewModel::selectFtpDirectory,
                    onRefresh = filesViewModel::refresh,
                    onPickExternal = {
                        // 抽屉先收起：系统选择器是另一个窗口，盖在抽屉上会闪一下再回来
                        showFiles = false
                        openLayersAfterImport = true
                        picker.launch(PACKAGE_MIME_TYPES)
                    },
                    onImport = { name ->
                        showFiles = false
                        openLayersAfterImport = true
                        viewModel.importFromInbox(name)
                    },
                    onDelete = filesViewModel::delete,
                    onDismissError = filesViewModel::dismissError,
                    onCancelDelete = filesViewModel::cancelDelete,
                    onExportPackage = {
                        scope.launch {
                            val exported = viewModel.exportPackage()
                            val action = if (exported.path != null) shareTitle else null
                            val result = sheetSnackbar.showSnackbar(
                                message = exported.message,
                                actionLabel = action,
                                duration = SnackbarDuration.Long,
                            )
                            if (result == SnackbarResult.ActionPerformed) {
                                exported.path?.let { path -> shareExportedFile(context, path, shareTitle) }
                            }
                        }
                    },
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
        val sheetState = rememberMapBoardSheetState()
        // 程序自己关抽屉要走收起动画：直接置 false 会在同一帧把它移出组合，M3 的收起动画
        // 一步都跑不到（用户 2026-12-10 报“点缩放到轨迹，抽屉关闭没有动画”）
        val dismissTrackSheet = rememberAnimatedSheetDismiss(sheetState) { showTrack = false }
        val sheetSnackbar = remember { SnackbarHostState() }
        // 每次打开重读列表与未结束会话：别处可能改了未结束状态、某条的 GPX 刚生成、
        // 或库里那条已经不在（记录中的会话不进列表，见 A8 裁决）
        LaunchedEffect(Unit) { trackViewModel.onOpened() }
        MapBoardSheet(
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
                    onStart = startTrack,
                    // 记录区显示的就是“正在记录的这条”，所以用时一律用墙钟覆盖；
                    // 空闲态面板里没有统计网格，传 null 即可
                    recordDurationMillis = if (trackState.recording) recordDuration else null,
                    onStop = stopTrack,
                    // 演示模式下所有会碰仓储的动作都换成空实现/只切演示状态，
                    // 否则点“开始记录”会真的建会话、拉权限框、起前台服务
                    onResume = if (demo) ({ DesignDemo.recording.value = true }) else ({ requestStart(true, null) }),
                    onFinishLeftover = if (demo) ({}) else trackViewModel::finishLeftover,
                    onHideAll = if (demo) ({ showTrack = false }) else trackViewModel::hideAll,
                    // 记录中“关闭其它轨迹”只清非 live 的层；演示模式没有真图层，什么都不做
                    onHideOthers = if (demo) ({}) else trackViewModel::hideOthers,
                    // 行内开关就是“看不看这条”：不收起抽屉，用户可以连着开/关几条再一起看
                    onToggleVisible = { id, visible ->
                        if (!demo) trackViewModel.setVisible(id, visible)
                    },
                    // 缩放要看得见：先让地图动起来，抽屉再带着收起动画滑下去
                    onZoomTo = { id ->
                        if (!demo) trackViewModel.zoomToTrack(id)
                        dismissTrackSheet()
                    },
                    onDelete = if (demo) ({ _: Long -> }) else trackViewModel::delete,
                    onExport = { id ->
                        if (!demo) {
                            pendingExportId = id
                            val name = trackState.sessions.firstOrNull { it.id == id }?.name ?: "track"
                            trackExportPicker.launch("$name.gpx")
                        }
                    },
                    onRetryGpx = if (demo) ({ _: Long -> }) else trackViewModel::retryGpx,
                    // 已停止的轨迹接着记（D3）：走与崩溃恢复同一套用例，只是点名了会话 id；
                    // 权限门禁与开始记录相同——少了它，权限被撤之后再点会建出没有点的会话
                    onResumeTrack = if (demo) {
                        ({ _: Long -> })
                    } else {
                        ({ id: Long ->
                            requestStart(true, id)
                        })
                    },
                    onShare = if (demo) ({ _: Long -> }) else trackViewModel::share,
                    // 演示模式的轨迹是假的，详情页按 id 去库里查会失败，所以不给入口
                    onChart = if (demo) {
                        ({ _: Long -> })
                    } else {
                        ({ id: Long ->
                            // 先收起轨迹面板：否则从详情页返回时它还盖在地图上
                            showTrack = false
                            openDetail(id)
                        })
                    },
                    // GPX 的 MIME 在文件管理器之间不统一（有的报 octet-stream），所以多列几个
                    onImportGpx = if (demo) {
                        ({})
                    } else {
                        ({
                            trackGpxPicker.launch(
                                arrayOf(
                                    "application/gpx+xml",
                                    "application/xml",
                                    "text/xml",
                                    "application/octet-stream",
                                ),
                            )
                        })
                    },
                    onDismissMessage = if (demo) ({}) else trackViewModel::dismissMessage,
                    onBack = trackViewModel::dismissBlocked,
                    modifier = Modifier.safeDrawingPadding(),
                )
            }
        }
    }

    // 缩放到图层：与其他面板统一成底部抽屉（原来是一个居中的列表对话框，
    // 在小屏上弹窗会盖住多半张地图，也和另外四个抽屉不是一套交互）
    if (showZoomTargets) {
        val sheetState = rememberMapBoardSheetState()
        MapBoardSheet(
            onDismissRequest = { showZoomTargets = false },
            sheetState = sheetState,
            contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = sheetMaxHeight)
                    .safeDrawingPadding()
                    .padding(horizontal = MbSpacing.page),
            ) {
                Text(
                    text = stringResource(R.string.map_action_zoom_layer),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(vertical = MbSpacing.sm),
                )
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = MbSpacing.md),
                ) {
                    MenuRow(
                        text = stringResource(R.string.map_action_zoom_all),
                        onClick = {
                            showZoomTargets = false
                            viewModel.zoomToAll()
                        },
                    )
                    // 只列已经打开的图层：缩放到一个看不见的图层等于“点了没反应”
                    val zoomable = state.layers.filter { it.visible }
                    if (zoomable.isEmpty()) {
                        Text(
                            text = zoomNoLayersText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = MbSpacing.sm),
                        )
                    }
                    zoomable.forEach { layer ->
                        MenuRow(
                            text = layer.displayName,
                            onClick = {
                                showZoomTargets = false
                                viewModel.zoomToLayer(layer.id)
                            },
                        )
                    }
                }
            }
        }
    }

    // 测量：与“文件”“缩放到”一致的底部抽屉，先选长度还是面积（原版就是这么二选一），再点地图加点
    if (showMeasureMenu) {
        val measureSheetState = rememberMapBoardSheetState()
        MapBoardSheet(
            onDismissRequest = { showMeasureMenu = false },
            sheetState = measureSheetState,
            contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .safeDrawingPadding()
                    .padding(horizontal = MbSpacing.page, vertical = MbSpacing.sm),
            ) {
                Text(
                    text = stringResource(R.string.measure_menu_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(vertical = MbSpacing.sm),
                )
                MenuRow(stringResource(R.string.measure_menu_length)) {
                    showMeasureMenu = false
                    viewModel.startMeasure(MeasureMode.LENGTH)
                }
                MenuRow(stringResource(R.string.measure_menu_area)) {
                    showMeasureMenu = false
                    viewModel.startMeasure(MeasureMode.AREA)
                }
                MenuRow(stringResource(R.string.measure_menu_coordinate)) {
                    showMeasureMenu = false
                    viewModel.startMeasure(MeasureMode.COORDINATE)
                }
            }
        }
    }

    // 绘制：先选图层（只列可编辑的），再进编辑器
    if (showDrawLayers) {
        val drawable = remember(showDrawLayers) { viewModel.drawableLayers() }
        val drawSheetState = rememberMapBoardSheetState()
        MapBoardSheet(
            onDismissRequest = { showDrawLayers = false },
            sheetState = drawSheetState,
            contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .safeDrawingPadding()
                    .padding(horizontal = MbSpacing.page, vertical = MbSpacing.sm),
            ) {
                Text(
                    text = stringResource(R.string.edit_layer_picker_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(vertical = MbSpacing.sm),
                )
                if (drawable.isEmpty()) {
                    Text(
                        text = stringResource(R.string.edit_layer_picker_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = MbSpacing.sm),
                    )
                } else {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        drawable.forEach { layer ->
                            MenuRow(text = layer.displayName) {
                                showDrawLayers = false
                                viewModel.startDraw(layer.id)
                            }
                        }
                    }
                }
            }
        }
    }


    // 查询要素：条件抽屉 → 应用后高亮全部命中、缩放到结果，并把结果清单交给属性表抽屉。
    // 字段读回来之前不弹抽屉：`QuerySheet` 用 `remember(initial)` 记住初始条件，
    // 字段为空时它会记下一个“没选字段”的草稿，之后字段到了也不会自己补上。
    // 条件不合法时抽屉**留着**并在里面提示：关掉抽屉再换个地方报错，用户找不到是哪儿填错了
    var querySheetError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(state.query?.layerId) { querySheetError = null }
    state.query?.takeIf { !it.loading }?.let { query ->
        QuerySheet(
            fields = query.fields,
            initial = FeatureQuery(),
            error = querySheetError,
            onApply = { applied ->
                when (val built = QueryWhereBuilder.build(applied)) {
                    is QueryWhereBuilder.Result.Invalid -> querySheetError = built.reason

                    is QueryWhereBuilder.Result.Built -> {
                        querySheetError = null
                        viewModel.closeQuery()
                        // 条件跟页数据一起发：先 open 再 applyQuery 会并发两次 load，
                        // 先到的那次（没带条件）可能把筛选结果覆盖成全量
                        attributeTable.open(query.layerId, query.layerName, applied)
                        viewModel.selectQueryResults(query.layerId, applied)
                    }
                }
            },
            onClear = { viewModel.closeQuery() },
            onDismiss = { viewModel.closeQuery() },
        )
    }

    // 属性表抽屉：与其它面板同形态；关掉不丢筛选与页码，所以定位之后还能一键回到原处
    if (tableState.visible) {
        val tableSheetState = rememberMapBoardSheetState()
        MapBoardSheet(
            onDismissRequest = { attributeTable.close() },
            sheetState = tableSheetState,
            contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = sheetMaxHeight),
            ) {
                AttributeTablePanel(
                    state = tableState,
                    onClose = { attributeTable.close() },
                    onLocate = { objectId ->
                        // 收抽屉再定位：选中与摘要卡在地图上，抽屉盖着就看不见
                        attributeTable.close()
                        viewModel.locateFeature(tableState.layerId, objectId)
                    },
                    onApplyQuery = attributeTable::applyQuery,
                    onClearQuery = attributeTable::clearQuery,
                    onDismissQueryError = attributeTable::dismissQueryError,
                    onPageSize = attributeTable::setPageSize,
                    onPrevious = attributeTable::previousPage,
                    onNext = attributeTable::nextPage,
                    onRetry = attributeTable::retry,
                    onExportCsv = attributeTable::exportCsv,
                    onExportGeoJson = attributeTable::exportGeoJson,
                    onDismissMessage = attributeTable::dismissMessage,
                    modifier = Modifier.safeDrawingPadding(),
                )
            }
        }
    }

    // 删除图层：二次确认（要素一起消失，不可撤销）
    deleteCandidate?.let { layer ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            title = { Text(stringResource(R.string.layers_delete_title)) },
            text = { Text(stringResource(R.string.layers_delete_body, layer.displayName)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteCandidate = null
                        viewModel.removeLayer(layer)
                    },
                ) {
                    Text(
                        text = stringResource(R.string.files_action_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteCandidate = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    // 属性抽屉：会话内（新建/编辑中）与表内要素共用
    state.attributeEditor?.let { editor ->
        AttributeEditorSheet(
            editor = editor,
            message = editor.message,
            messageToken = editor.messageToken,
            onUpdate = viewModel::updateAttribute,
            onSave = viewModel::saveAttributes,
            onDismiss = viewModel::dismissAttributeEditor,
            onMessageShown = viewModel::dismissAttributeMessage,
        )
    }

    // 长按“定位”：原版弹“定位 / 导航 / 指南针”三选，直接映射到 Esri 的 autoPanMode
    if (showLocateMenu) {
        AlertDialog(
            onDismissRequest = { showLocateMenu = false },
            title = { Text(stringResource(R.string.map_locate_mode_title)) },
            text = {
                Column {
                    MenuRow(stringResource(R.string.map_locate_follow)) {
                        showLocateMenu = false
                        viewModel.setFollowMode(FollowMode.RECENTER)
                    }
                    MenuRow(stringResource(R.string.map_locate_navigation)) {
                        showLocateMenu = false
                        viewModel.setFollowMode(FollowMode.NAVIGATION)
                    }
                    MenuRow(stringResource(R.string.map_locate_compass)) {
                        showLocateMenu = false
                        viewModel.setFollowMode(FollowMode.COMPASS)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLocateMenu = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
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

/**
 * 量算结果卡。
 *
 * 放在地图上方中间而不是底部：底部已经被功能栏与摘要卡占着，而量算时用户的眼睛在
 * 地图上，数值贴着地图顶端最容易同时看到。
 */
@Composable
private fun MeasureCard(measure: MeasureState, modifier: Modifier = Modifier) {
    MbFloatSurface(modifier = modifier, shape = MaterialTheme.shapes.medium) {
        Column(modifier = Modifier.padding(horizontal = MbSpacing.md, vertical = MbSpacing.sm)) {
            Text(
                text = stringResource(
                    when {
                        measure.isArea -> R.string.measure_title_area
                        measure.isCoordinate -> R.string.measure_title_coordinate
                        else -> R.string.measure_title_length
                    },
                ),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (measure.isCoordinate) {
                val point = measure.coordinate
                val context = LocalContext.current
                // 复制成“经度,纬度”：野外要把坐标发给别人，逐位手抄不现实。
                // 只有拿到坐标之后才可点：占位符不是信息，复制出一串“—”只会让人以为复制坏了
                val copyText = point?.let {
                    "${coordinateText(it.longitude)},${coordinateText(it.latitude)}"
                }
                Column(
                    modifier = if (copyText != null) {
                        Modifier
                            .clip(MaterialTheme.shapes.small)
                            .clickable { copyMeasureCoordinate(context, copyText) }
                    } else {
                        Modifier
                    },
                ) {
                    CoordinateRow(stringResource(R.string.measure_longitude), point?.longitude)
                    CoordinateRow(stringResource(R.string.measure_latitude), point?.latitude)
                }
            } else {
                Text(
                    text = if (measure.isArea) {
                        measureAreaText(measure.areaSquareMeters).resolve()
                    } else {
                        measureLengthText(measure.lengthMeters).resolve()
                    },
                    style = MaterialTheme.typography.titleLarge,
                    fontFamily = FontFamily.Monospace,
                )
                Text(
                    text = stringResource(R.string.measure_point_count, measure.pointCount),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // 结束测量的入口只有一个“测量”按钮，卡片里必须说清楚，否则用户会一直点地图
            Text(
                text = stringResource(R.string.measure_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 经纬度一行：标签 + 六位小数；还没点过地图时显示占位符。 */
@Composable
private fun CoordinateRow(label: String, degrees: Double?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(32.dp),
        )
        Text(
            text = degrees?.let { coordinateText(it) } ?: UNKNOWN_VALUE,
            style = MaterialTheme.typography.titleMedium,
            fontFamily = FontFamily.Monospace,
        )
    }
}

/**
 * 量算经纬度复制：文本是“经度,纬度”。
 *
 * Android 13 起系统自己在屏幕下方弹“已复制”，再补一条 Toast 就是两条提示叠在一起；
 * 旧版本没有系统提示，才补一条。
 */
private fun copyMeasureCoordinate(context: android.content.Context, value: String) {
    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
        as? android.content.ClipboardManager ?: return
    clipboard.setPrimaryClip(
        android.content.ClipData.newPlainText(
            context.getString(R.string.measure_title_coordinate),
            value,
        ),
    )
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) {
        android.widget.Toast.makeText(
            context,
            context.getString(R.string.measure_coordinate_copied, value),
            android.widget.Toast.LENGTH_SHORT,
        ).show()
    }
}

/**
 * 对话框里的一行可选条目：左对齐、整行可点。
 *
 * 不用 `TextButton`：它默认把文字居中，一串图层名看起来像一排链接，也看不出这是一份清单。
 */
@Composable
private fun MenuRow(text: String, onClick: () -> Unit) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .padding(horizontal = MbSpacing.sm, vertical = MbSpacing.md),
    )
}

/** 气泡默认宽度，用来估算初始位置（实际宽度由内容决定）。 */
private val BUBBLE_WIDTH_DP = 220.dp

/**
 * 恢复持久化位置时给底部留的余量：气泡本身的高度（三行约 96dp）+ 底栏。
 *
 * 底部不加这道：横屏把气泡拖到底存下的比例，换回竖屏后气泡会整个落到底栏下面。
 */
private val BUBBLE_RESTORE_RESERVE_DP = 96f + 88f

/** 平板/横屏时右下胶囊的高度（与 MapBottomBar 的项高一致）。 */
private val FLOATING_BAR_HEIGHT = 64.dp
/**
 * 分享刚导出的文件（`.mbmpkg`）。
 *
 * 导出落在应用私有目录，文件管理器看不见；用 FileProvider 暴露成 content:// 才能发出去。
 * 失败只记日志：分享失败不该反过来影响“已导出成功”这个事实。
 */
private fun shareExportedFile(context: android.content.Context, path: String, title: String) {
    runCatching {
        val uri = androidx.core.content.FileProvider.getUriForFile(
            context,
            context.packageName + ".fileprovider",
            java.io.File(path),
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, title))
    }.onFailure { Timber.w(it, "分享导出文件失败：%s", path) }
}

/**
 * 轨迹点气泡可拖动的边界（dp）：上让开状态栏，下让开底栏与导航条。
 *
 * 单独成类型是为了在 `pointerInput` 里用 `rememberUpdatedState` 读**最新**边界：拖动手势块
 * 只在首次组合时捕获变量，旋转或卡片变高之后仍用旧边界会把卡片锁在错误位置。
 */
private data class CalloutBounds(val minX: Dp, val maxX: Dp, val minY: Dp, val maxY: Dp)
