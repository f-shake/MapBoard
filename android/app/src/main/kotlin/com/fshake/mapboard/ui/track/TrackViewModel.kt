package com.fshake.mapboard.ui.track

import androidx.lifecycle.ViewModel
import com.fshake.mapboard.R
import com.fshake.mapboard.data.track.TrackServiceLauncher
import com.fshake.mapboard.domain.error.TrackError
import com.fshake.mapboard.domain.error.TrackNotice
import com.fshake.mapboard.domain.model.SpeedScale
import com.fshake.mapboard.domain.model.TrackGeometry
import com.fshake.mapboard.domain.model.TrackPoint
import com.fshake.mapboard.domain.model.TrackSession
import com.fshake.mapboard.domain.model.TrackSessionState
import com.fshake.mapboard.domain.model.TrackStatus
import com.fshake.mapboard.domain.repo.MapRepository
import com.fshake.mapboard.domain.repo.SettingsRepository
import com.fshake.mapboard.domain.repo.TrackDeleteResult
import com.fshake.mapboard.domain.repo.TrackExportResult
import com.fshake.mapboard.domain.repo.TrackFinishResult
import com.fshake.mapboard.domain.repo.TrackImportResult
import com.fshake.mapboard.domain.repo.TrackLoadResult
import com.fshake.mapboard.domain.repo.TrackRepository
import com.fshake.mapboard.domain.repo.TrackShareResult
import com.fshake.mapboard.domain.repo.TrackStartResult
import com.fshake.mapboard.domain.repo.TrackStopResult
import com.fshake.mapboard.domain.track.SpeedSmoother
import com.fshake.mapboard.domain.track.TrackColorScale
import com.fshake.mapboard.domain.track.TrackMath
import com.fshake.mapboard.domain.track.TrackViewport
import com.fshake.mapboard.domain.usecase.DeleteTrackUseCase
import com.fshake.mapboard.domain.usecase.ExportTrackUseCase
import com.fshake.mapboard.domain.usecase.FindUnfinishedTrackUseCase
import com.fshake.mapboard.domain.usecase.FinishLeftoverTrackUseCase
import com.fshake.mapboard.domain.usecase.ListTracksUseCase
import com.fshake.mapboard.domain.usecase.LoadTrackUseCase
import com.fshake.mapboard.domain.usecase.ResumeTrackUseCase
import com.fshake.mapboard.domain.usecase.StartTrackUseCase
import com.fshake.mapboard.domain.usecase.StopTrackUseCase
import com.fshake.mapboard.ui.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * 轨迹：记录、停止、未结束会话、历史叠加与导出。
 *
 * 只做“把动作转给领域、把状态翻译成界面能用的形状”：读写库、生成文件、过滤点全在
 * `:data` 的 `TrackRepository` 里，本类不碰 SQLite、不碰 Esri 类型。
 *
 * **“看不看哪条轨迹”只有一根轴 [TrackUiState.visibleIds]**（A13，用户 2026-12-10 裁决）：
 * 列表每行一个显示开关，加入集合就画、移出就清，没有“选中/主轨迹”第二层状态。所以这里
 * 每个画线的入口都必须与 `clearTrack` 成对，否则地图与列表的开关会对不上。
 *
 * **记录中的叠加层追加**：`TrackRepository.stats` 里没有逐点坐标，只有汇总；逐点数据来自
 * `acceptedPoint`——它只发真的落库了的点。不能用 `marker`（原始采样）：那里面有被采点策略
 * 丢掉的点，画出来会多出一条横跨几公里的假线（模拟轨迹实测到过 7,265,700 km/h）。
 */
@HiltViewModel
class TrackViewModel @Inject constructor(
    private val repository: TrackRepository,
    private val serviceLauncher: TrackServiceLauncher,
    private val mapRepository: MapRepository,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    private val colorScale = TrackColorScale()

    private val startUseCase = StartTrackUseCase(repository)
    private val stopUseCase = StopTrackUseCase(repository)
    private val resumeUseCase = ResumeTrackUseCase(repository)
    private val finishLeftoverUseCase = FinishLeftoverTrackUseCase(repository)
    private val listUseCase = ListTracksUseCase(repository)
    private val loadUseCase = LoadTrackUseCase(repository)
    private val deleteUseCase = DeleteTrackUseCase(repository)
    private val exportUseCase = ExportTrackUseCase(repository)
    private val findUnfinishedUseCase = FindUnfinishedTrackUseCase(repository)

    private val _state = MutableStateFlow(TrackUiState())
    val state: StateFlow<TrackUiState> = _state.asStateFlow()

    /**
     * 协程作用域，不用 `viewModelScope`。
     *
     * 与 `FilesViewModel` 同一个理由：`viewModelScope` 固定在 `Dispatchers.Main`，本工程没有
     * kotlinx-coroutines-test，纯 JVM 单测里主调度器不可用，任何 `launch` 都会直接抛
     * `IllegalStateException`。Unconfined 下状态写 StateFlow 本来就线程安全，界面点按钮时就地
     * 跑到第一个挂起点，单测里则整段同步完成；生命周期与 `viewModelScope` 一致，在 [onCleared] 取消。
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    /**
     * 上一次已经追加到叠加层的点时刻，防止 StateFlow 的当前值在订阅时被重复追加。
     *
     * 速度不靠“记住上一个点”算：`levelsFor` 是按整条轨迹的相邻点一次性算的，
     * 这里只留时间戳用于去重。
     */
    private var lastAppendedTime: Instant? = null

    /** 正在记录的那条会话 id；只用来识别“记录结束”那一刻，与显示集合无关。 */
    private var liveSessionId: Long? = null

    init {
        // StateFlow 订阅时会立刻发一次当前值：那不是“新采样”，不能当成新点追加
        lastAppendedTime = repository.acceptedPoint.value?.timeUtc
        collectRepository()
        scope.launch { loadInitial() }
        // 速度单位跟着设置走：抽屉、气泡都读 state.speedUnit，不在各处直接查设置
        scope.launch {
            settingsRepository.settings.collect { settings ->
                _state.update { it.copy(speedUnit = settings.speedUnit) }
            }
        }
        // 方向与精度只有原始采样有（TrackPoint 里没有方向），而且它不随“在看哪条轨迹”变化
        scope.launch {
            repository.marker.collect { sample ->
                if (_state.value.liveFix != sample) {
                    _state.update { it.copy(liveFix = sample) }
                }
            }
        }
    }

    /** 面板打开时调用：记录中列表里会多出正在写的那一行，未结束会话也可能刚被别处改掉。 */
    fun onOpened() {
        scope.launch {
            refreshSessions()
            if (_state.value.session is TrackSessionState.Recording) {
                return@launch
            }
            // 先取再写：update 的 lambda 可能被重试，不能在里面做一次磁盘读
            val leftover = findLeftover()?.toRow()
            _state.update { it.copy(leftover = leftover) }
        }
    }

    /**
     * 启动时的接回提示（D11）。
     *
     * 与 [onOpened] 的区别：那个是打开轨迹抽屉才查，这个是进地图页就查一次——
     * 崩溃或被系统杀掉之后重开应用，用户不该先进抽屉才知道有半截轨迹。
     */
    fun promptLeftoverAtStartup() {
        scope.launch {
            if (_state.value.session is TrackSessionState.Recording) {
                return@launch
            }
            val leftover = findLeftover()?.toRow() ?: return@launch
            _state.update { it.copy(leftover = leftover, leftoverPrompt = true) }
        }
    }

    /** 关掉接回提示（先不管，稍后从轨迹抽屉处理）。 */
    fun dismissLeftoverPrompt() {
        _state.update { it.copy(leftoverPrompt = false) }
    }

    fun start() {
        if (_state.value.busy) {
            return
        }
        // 同一时间只允许一个 recording 会话：先让用户决定旧的怎么办，不要直接开
        if (_state.value.leftover != null) {
            _state.update { it.copy(pendingStartBlocked = true) }
            return
        }
        launchAction {
            when (val result = startUseCase.run()) {
                TrackStartResult.Started -> {
                    beginLiveOverlay()
                    if (!serviceLauncher.start()) {
                        // 没有前台身份的记录随时会被系统掐断，留着它只会写出一段没人认领的轨迹：
                        // 就地收尾（会话落库、状态回 Idle），再把错误报给用户（计划 §7 E10）
                        abandonAfterServiceFailure()
                        _state.update { it.copy(error = TrackError.ServiceStartFailed) }
                    }
                    refreshSessions()
                }

                // 已经在记录（例如通知栏先开过）不算错误，状态流本来就会把按钮切过去
                TrackStartResult.AlreadyRecording -> Unit

                is TrackStartResult.Failed -> _state.update { it.copy(error = result.error) }
            }
        }
    }

    fun stop() {
        if (_state.value.busy) {
            return
        }
        launchAction {
            val result = stopUseCase.run()
            // 无论收尾成败都把前台服务停掉：留着一个“正在记录”的通知比失败本身更糟
            serviceLauncher.stop()
            when (result) {
                is TrackStopResult.Stopped -> {
                    _state.update { it.copy(leftover = null) }
                    // 一个点连不成轨迹：仓储定稿了会话但没生成文件，按 E4 告诉用户，
                    // 而不是让列表里多一条 0 点的“正常轨迹”
                    if (!result.gpxWritten && result.session.stats.pointCount < 2) {
                        _state.update { it.copy(error = TrackError.NothingRecorded) }
                    }
                    refreshSessions()
                }

                TrackStopResult.Nothing -> Unit

                is TrackStopResult.Failed -> _state.update { it.copy(error = result.error) }
            }
        }
    }

    fun resume() = resumeTrack(null)

    /**
     * 续记：无参续的是崩溃留下的未结束会话，带 id 续的是用户挑的一条历史轨迹（A6 的 D3）。
     */
    fun resumeTrack(id: Long?) {
        if (_state.value.busy) {
            return
        }
        launchAction {
            _state.update { it.copy(pendingStartBlocked = false) }
            when (val result = resumeUseCase.run(id)) {
                TrackStartResult.Started -> {
                    _state.update { it.copy(leftover = null) }
                    beginLiveOverlay()
                    val live = repository.session.value as? TrackSessionState.Recording
                    if (live != null) {
                        // 续记要把已经写进库的点先画出来，否则地图上只有续记之后的那一小段
                        drawTrack(live.session.id, ZoomPolicy.AUTO)
                    }
                    if (!serviceLauncher.start()) {
                        abandonAfterServiceFailure()
                        _state.update { it.copy(error = TrackError.ServiceStartFailed) }
                    }
                    // 续记的那条从“历史行”变成“正在记录”，列表里必须立刻少掉这一行：
                    // 否则它在抽屉里留着一个开关与菜单，而开关点了会被“不许关实时线”静默吞掉
                    refreshSessions()
                }

                TrackStartResult.AlreadyRecording -> Unit

                is TrackStartResult.Failed -> _state.update { it.copy(error = result.error) }
            }
        }
    }

    /**
     * 前台服务起不来时，把刚开的会话就地收尾。
     *
     * 不叫 `stop()`：`stop()` 有 busy 守卫，而这里已经在 `launchAction` 里跑着，调它会直接返回。
     * 收尾失败也不额外报错——用户要看到的是“服务起不来”这一条。
     */
    private suspend fun abandonAfterServiceFailure() {
        serviceLauncher.stop()
        try {
            stopUseCase.run()
        } catch (e: Exception) {
            Timber.w(e, "服务启动失败后收尾会话失败")
        }
    }

    fun finishLeftover() {
        if (_state.value.busy) {
            return
        }
        launchAction {
            _state.update { it.copy(pendingStartBlocked = false) }
            when (val result = finishLeftoverUseCase.run()) {
                is TrackFinishResult.Finished -> {
                    _state.update { it.copy(leftover = null) }
                    if (!result.gpxWritten && result.session.stats.pointCount < 2) {
                        _state.update { it.copy(error = TrackError.NothingRecorded) }
                    }
                    refreshSessions()
                }

                is TrackFinishResult.Failed -> _state.update { it.copy(error = result.error) }
            }
        }
    }

    /**
     * 行尾显示开关：开则读点画线，关则清这一条。
     *
     * 这是“看不看这条轨迹”的唯一入口（列表行尾的 `Switch` 走它；点整行是开菜单，不经过这里）。
     * 是否移动视点由 [TrackViewport.needsZoom] 决定——看得见就不动，免得勾几条做对照时视点到处跳。
     */
    fun setVisible(id: Long, visible: Boolean) {
        if (_state.value.busy) {
            return
        }
        if (visible == (id in _state.value.visibleIds)) {
            return
        }
        // 正在记录的那条不在列表里，也没有开关；真被点什么也不许关（关了就看不见实时线）
        if (!visible && id == _state.value.recordingId) {
            return
        }
        launchAction {
            if (visible) {
                drawTrack(id, ZoomPolicy.AUTO)
            } else {
                conceal(id)
            }
        }
    }

    /** 行菜单“缩放到这条轨迹”：不管现在显不显示，都重画并缩放。 */
    fun zoomToTrack(id: Long) {
        if (_state.value.busy) {
            return
        }
        launchAction { drawTrack(id, ZoomPolicy.FORCE) }
    }

    /** 关闭全部轨迹（空闲态）。记录中不显示这个入口，改用 [hideOthers]。 */
    fun hideAll() {
        if (_state.value.busy) {
            return
        }
        launchAction {
            if (_state.value.recordingId != null) {
                // 记录中“关掉全部”不能把实时线也关掉，退化成“关闭其它”
                hideOthersLocked()
                return@launchAction
            }
            try {
                mapRepository.clearTracks()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 地图还没挂上时清叠加会抛，但界面状态仍要回到“没有叠加”
                Timber.w(e, "清除轨迹叠加失败")
            }
            _state.update {
                it.copy(
                    visibleIds = emptySet(),
                    callout = null,
                    message = UiText.Literal(TrackNotice.Hidden.userMessage()),
                )
            }
            clearPointHighlightQuietly()
        }
    }

    /** 关闭其它轨迹（记录中）：只清非 live 的层，正在记录那条始终留着。 */
    fun hideOthers() {
        if (_state.value.busy) {
            return
        }
        launchAction { hideOthersLocked() }
    }

    /**
     * 从系统文件选择器导入一份 GPX。
     *
     * 导入成功后立刻显示并（视情况）缩放到它：用户从别的 App 拿一条轨迹过来，目的就是看它。
     */
    fun importGpx(uri: String) {
        if (_state.value.busy) {
            return
        }
        launchAction {
            when (val result = repository.importGpx(uri)) {
                is TrackImportResult.Imported -> {
                    refreshSessions()
                    drawTrack(result.sessionId, ZoomPolicy.AUTO)
                    _state.update {
                        it.copy(
                            message = UiText.Res(
                                R.string.track_import_done,
                                listOf(result.name, result.pointCount),
                            ),
                        )
                    }
                }

                is TrackImportResult.Failed -> _state.update {
                    it.copy(message = UiText.Literal(result.error.userMessage()))
                }
            }
        }
    }

    fun delete(id: Long) {
        val recording = _state.value.session as? TrackSessionState.Recording
        if (recording?.session?.id == id) {
            _state.update { it.copy(message = UiText.Res(R.string.track_delete_recording)) }
            return
        }
        launchAction {
            when (val result = deleteUseCase.run(id)) {
                TrackDeleteResult.Deleted -> {
                    // 不管它显不显示都要清：地图上可能还留着一条已经删掉的线，而列表里
                    // 已经找不到它的开关，用户再也没有入口把它关掉
                    clearLayer(id)
                    _state.update { state ->
                        val callout = state.callout?.takeIf { it.trackId != id.toString() }
                        state.copy(visibleIds = state.visibleIds - id, callout = callout)
                    }
                    if (_state.value.leftover?.id == id) {
                        _state.update { it.copy(leftover = null) }
                    }
                    refreshSessions()
                }

                is TrackDeleteResult.Failed -> _state.update {
                    it.copy(message = UiText.Literal(result.error.userMessage()))
                }
            }
        }
    }

    /** 导出到系统文件选择器给的 uri；[uri] 由宿主拿到后再传进来，ViewModel 不碰 SAF。 */
    fun export(id: Long, uri: String) {
        if (_state.value.busy) {
            return
        }
        launchAction {
            when (val result = exportUseCase.run(id, uri)) {
                TrackExportResult.Exported -> _state.update {
                    it.copy(message = UiText.Literal(TrackNotice.Exported.userMessage()))
                }

                // 导出失败不需要用户做决定（换个位置重试即可），走一次性提示而不是对话框
                is TrackExportResult.Failed -> _state.update {
                    it.copy(message = UiText.Literal(result.error.userMessage()))
                }
            }
        }
    }

    /**
     * 重试生成 GPX。
     *
     * 只对“已结束但文件没落盘”的会话有意义（磁盘满、导出中断留下的那种）。生成成功会
     * 刷新列表让“未生成文件”标签消失；仍失败就保留标签并给一次性提示，不弹对话框——
     * 用户能做的只有“再点一次”或“先清点空间”。
     */
    fun retryGpx(id: Long) {
        val row = _state.value.sessions.firstOrNull { it.id == id }
        if (row == null || !row.gpxMissing) {
            return
        }
        launchAction {
            when (val result = repository.retryGpx(id)) {
                is TrackFinishResult.Finished -> {
                    // 文件仍没生成：仓储已经投递了 GpxPending（“可在列表里重试”），
                    // 这里再拼一句“未生成文件”只会盖掉那条更具体的提示
                    if (!result.gpxWritten && result.session.stats.pointCount < 2) {
                        _state.update { it.copy(error = TrackError.NothingRecorded) }
                    }
                    refreshSessions()
                }

                is TrackFinishResult.Failed -> _state.update { it.copy(error = result.error) }
            }
        }
    }

    /**
     * 跟随开关。
     *
     * `MapRepository` 接口上没有跟随（`LocationDisplay.autoPanMode` 是 Esri 类型），所以这里
     * 只翻转状态。宿主把它桥到 `MapViewModel.setFollowEnabled`（该方法已存在）即可生效。
     * 停止记录时本类会自动把 [TrackUiState.follow] 置回 false。
     */
    fun toggleFollow() {
        _state.update { it.copy(follow = !it.follow) }
    }

    /**
     * 把定位显示那边的真实跟随状态同步回来。
     *
     * 用户在地图上拖一把，Esri 会自己把 `autoPanMode` 退回 `Off`——如果开关只往下发不往上读，
     * 界面会一直显示“跟随中”，而地图早就不跟了，用户得先关再开才能恢复。
     */
    fun syncFollow(enabled: Boolean) {
        if (_state.value.follow == enabled) {
            return
        }
        _state.update { it.copy(follow = enabled) }
    }

    fun dismissBlocked() {
        _state.update { it.copy(pendingStartBlocked = false) }
    }

    /**
     * 点中轨迹线：查那个点的详情并开气泡。
     *
     * 索引与 [trackId] 来自地图侧的几何命中（[MapRepository.identifyTrack]）：多条轨迹同时
     * 显示时，必须按命中的那条去查，否则会查出另一条轨迹上的点。查不到就不开气泡，也不清掉
     * 已有的那张——用户点空白才关。
     */
    fun showPointInfo(trackId: String, pointIndex: Int) {
        // 记录中的那条也走这条路：它的 id 与地图上的层 id 一致
        val sessionId = trackId.toLongOrNull() ?: return
        scope.launch {
            val info = try {
                repository.pointInfo(sessionId, pointIndex)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "读取轨迹点详情失败")
                null
            }
            if (info != null) {
                // 地图上标出这个点：卡片本身是固定位置，用户靠这个圆环知道它指哪一颗
                runCatching { mapRepository.highlightTrackPoint(trackId, pointIndex) }
                _state.update {
                    it.copy(callout = TrackCalloutUi(info = info, trackId = trackId))
                }
            }
        }
    }

    /**
     * 分享一条 GPX。
     *
     * 与导出分开：导出让用户挑存哪儿，分享交给系统面板（微信、邮件、网盘）。
     * 仓储会把文件变成 `content://` uri（没有定稿文件时现算一份到 cache），
     * 界面拿到 uri 立刻发 `ACTION_SEND`，然后调 [clearShare]。
     */
    fun share(id: Long) {
        if (_state.value.busy) {
            return
        }
        launchAction {
            when (val result = repository.share(id)) {
                is TrackShareResult.Ready -> _state.update {
                    it.copy(
                        shareFile = ShareFileUi(
                            uri = result.uri,
                            fileName = result.fileName,
                            mimeType = result.mimeType,
                        ),
                    )
                }

                is TrackShareResult.Failed -> _state.update {
                    it.copy(message = UiText.Literal(result.error.userMessage()))
                }
            }
        }
    }

    /** 分享面板发出去了：清掉待分享状态，避免重组时重复弹出。 */
    fun clearShare() {
        if (_state.value.shareFile == null) {
            return
        }
        _state.update { it.copy(shareFile = null) }
    }

    /** 关掉气泡（点地图空白、点气泡右上叉、打开抽屉）。 */
    fun dismissCallout() {
        if (_state.value.callout == null) {
            return
        }
        _state.update { it.copy(callout = null) }
        // 标志与卡片是一对：卡片关了，地图上那个圈也要收掉。
        // 图形只能在主线程改，仓储内部会自己切线程，所以这里必须走协程
        scope.launch { clearPointHighlightQuietly() }
    }

    /**
     * 宿主在“FINE 没拿到”时调用。
     *
     * 权限申请发生在 Compose 层（ViewModel 不碰 Context），但文案与“去设置”的引导
     * 属于业务判定，所以由这里落成 [TrackError.FinePermissionMissing] 让界面统一弹 E1。
     */
    fun onLocationPermissionDenied() {
        _state.update { it.copy(error = TrackError.FinePermissionMissing) }
    }

    /**
     * 宿主在“通知权限被拒”时调用。
     *
     * 记录照常（前台服务不需要通知权限也能跑），但用户看不到常驻通知，也就看不到通知栏里的
     * “停止”——这必须说出来，否则他只会觉得“通知没出来，可能没在记”。
     */
    fun onNotificationDenied() {
        _state.update { it.copy(message = UiText.Literal(TrackNotice.NotificationDenied.userMessage())) }
    }

    fun dismissMessage() {
        _state.update { it.copy(message = null) }
    }

    fun dismissError() {
        _state.update { it.copy(error = null) }
    }

    override fun onCleared() {
        super.onCleared()
        scope.cancel()
    }

    private fun collectRepository() {
        scope.launch {
            repository.session.collect { onSessionChanged(it) }
        }
        scope.launch {
            repository.stats.collect { stats ->
                // 只在记录期间认这份数字：它是“我正在记的这条”的实时汇总。
                // 停止后仓储仍会留着最后一次的值，而那时抽屉里没有统计可显示
                if (_state.value.session is TrackSessionState.Recording) {
                    _state.update { it.copy(stats = stats) }
                }
            }
        }
        scope.launch {
            repository.acceptedPoint.collect { onAccepted(it) }
        }
        // 卫星与气压：仓储只在记录期间发布，停记后自己会变回 null，界面那一格随之消失
        scope.launch {
            repository.gnss.collect { snapshot ->
                _state.update { it.copy(gnss = snapshot) }
            }
        }
        scope.launch {
            repository.barometer.collect { reading ->
                _state.update {
                    it.copy(
                        barometer = reading?.let { state ->
                            BarometerUi(pressureHpa = state.pressureHpa, deltaMeters = state.deltaMeters)
                        },
                    )
                }
            }
        }
        scope.launch {
            repository.notice.collect { notice ->
                if (notice != null) {
                    // 库写不进去了需要用户处理（E11），按对话框而不是一次性提示呈现
                    if (notice is TrackNotice.DatabaseFailed) {
                        _state.update { it.copy(error = TrackError.DatabaseFailed(notice.detail)) }
                    } else {
                        _state.update { it.copy(message = UiText.Literal(notice.userMessage())) }
                    }
                    // 提示只该弹一次：取走，避免每次重建面板都重弹
                    repository.dismissNotice()
                    if (notice == TrackNotice.GpxPending) {
                        refreshSessions()
                    }
                }
            }
        }
    }

    private suspend fun loadInitial() {
        refreshSessions()
        if (_state.value.session is TrackSessionState.Recording) {
            return
        }
        val leftover = findLeftover()?.toRow()
        _state.update { it.copy(leftover = leftover) }
    }

    /**
     * 找未结束会话。
     *
     * 读失败只记日志、不弹对话框：进 App 时数据库偶发打不开不该把整页挡住，列表为空
     * 也不影响开始新记录（真写不进去时 `start()` 会带出数据库错误）。
     */
    private suspend fun findLeftover(): TrackSession? = try {
        findUnfinishedUseCase.run()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Timber.w(e, "查找未结束轨迹失败")
        null
    }

    /**
     * 重读历史列表，并顺手剪掉“已经不在列表、也不是正在记录”的显示项。
     *
     * 剪枝是防御：会话被别处删掉、或列表刷新拿到的是新库，集合里可能留着一条既没有开关
     * 也没有层的 id——不剪的话“关闭全部轨迹”会一直亮着。
     */
    private suspend fun refreshSessions() {
        try {
            // 正在记录的那条不进列表（用户 2026-12-07 裁决）：它的数字在记录区，
            // 列表里再出现一次既重复，又让人以为能把它当历史轨迹点详情。
            // `liveId` 必须在 `list()` 之后读：列表查询会挂起，期间用户可能刚点了“开始记录”，
            // 先读再查会拿旧快照去剪枝，把刚开始记录的那条当成“已不在列表”清掉。
            val sessions = listUseCase.run()
            val liveId = (repository.session.value as? TrackSessionState.Recording)?.session?.id
            val rows = sessions
                .filter { row -> row.id != liveId }
                .map { it.toRow() }
            val listed = rows.mapTo(HashSet()) { it.id }
            val stray = _state.value.visibleIds - listed - setOfNotNull(liveId)
            stray.forEach { clearLayer(it) }
            _state.update { it.copy(sessions = rows, visibleIds = it.visibleIds - stray) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "读取轨迹列表失败")
        }
    }

    private fun onSessionChanged(session: TrackSessionState) {
        val recording = session as? TrackSessionState.Recording
        if (recording != null) {
            if (liveSessionId != recording.session.id) {
                liveSessionId = recording.session.id
                _state.update { it.copy(leftover = null) }
            }
            // 记录中的那条也是“已显示”的一条：多轨迹显示时它不特殊，只是会自动变长
            _state.update { it.copy(visibleIds = it.visibleIds + recording.session.id) }
        } else if (liveSessionId != null && session is TrackSessionState.Idle) {
            val finished = liveSessionId
            liveSessionId = null
            // 会话在自己没收尾的情况下直接回到 Idle（库写失败、定位被系统掐掉）：前台服务还亮着
            // “正在记录”的通知，而记录其实已经停了。这里补一刀，保证“停记录 = 通知消失”。
            // 只在 Idle 上做：`Stopping` 是正常收尾的中间态，那时 GPX 还没写完，撤掉前台身份
            // 会让写文件那一段失去保护（计划 §3.3 的顺序是“写文件 → 再停服务”）。
            serviceLauncher.stop()
            if (finished != null) {
                scope.launch { redrawFinished(finished) }
            }
        }
        _state.update { current ->
            current.copy(
                session = session,
                // 停止后不再跟随：跟着一个已经停下的位置没有意义，还会让用户以为还在定位
                follow = if (recording != null) current.follow else false,
                stats = when {
                    // 空闲态没有统计可显示：抽屉上半在这一态只剩操作按钮与列表
                    session is TrackSessionState.Idle -> null
                    // 开始/续记时把仓储已有的实时统计接过来：`resumeLocked` 是“先发重放统计、
                    // 再切 Recording”，收集器在那一拍还没看到 Recording 会把它丢掉
                    recording != null -> repository.stats.value ?: current.stats
                    else -> current.stats
                },
                leftover = if (recording != null) {
                    current.leftover?.takeIf { it.id != recording.session.id }
                } else {
                    current.leftover
                },
            )
        }
    }

    /**
     * 有一个点落库了。
     *
     * 只往**正在记录的那条**的层里追加，与列表里开关开着的其它轨迹无关——地图侧一条轨迹
     * 一层（`trackLayers` 按 id 存），两条线的点不会混。
     */
    private suspend fun onAccepted(point: TrackPoint?) {
        if (point == null) {
            return
        }
        if (point.timeUtc == lastAppendedTime) {
            return
        }
        val recording = _state.value.session as? TrackSessionState.Recording ?: return
        lastAppendedTime = point.timeUtc
        try {
            mapRepository.appendTrackPoint(
                trackId = recording.session.id.toString(),
                point = point.asGeoPoint(),
                // 记录中不按速度着色（用户 2026-12-06 裁决 Q22A/Q23A）：只有一条蓝线在长。
                // 停止后与重新打开时由 levelsFor 按最终分布整条着色
                level = RECORDING_LEVEL,
                newSegment = point.startsSegment,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 这里抛出去会把这个收集协程整个带走，之后再也不会有实时线；记日志继续
            Timber.w(e, "追加轨迹点失败")
        }
    }

    /**
     * 记录结束：按最终速度分布把这条线重画一遍。
     *
     * 记录中是单色蓝（Q22A/Q23A），停止后才是“按快慢上色”的那条线；不重画的话它会一直停在
     * 记录中的样子，与重新打开同一条轨迹看到的颜色不一样。**不缩放**：停止那一刻视点不该跳，
     * 用户可能正把地图拖在别处看。
     *
     * 读不到点（库抛错）就保持原地那条线：宁可颜色旧，也不要把有数据的轨迹从图上抹掉。
     * 少于两点连不成线，清掉层与开关——否则“关闭全部轨迹”会一直亮着（E4 的另一半）。
     *
     * 整条轨迹只读一遍：点数判断与绘图用同一份几何，几千点的轨迹不必再重放一次统计。
     */
    private suspend fun redrawFinished(id: Long) {
        val geometry = loadGeometry(id) ?: return
        if (geometry.points.size < 2) {
            conceal(id)
            return
        }
        renderLoaded(id, geometry, ZoomPolicy.NEVER)
    }

    /**
     * 读一条轨迹并画成叠加层。
     *
     * [zoom] 决定画完要不要缩放：[ZoomPolicy.FORCE] 无条件缩放（用户点了“缩放到这条轨迹”），
     * [ZoomPolicy.AUTO] 交给 [TrackViewport.needsZoom]（看得见就不动视点），
     * [ZoomPolicy.NEVER] 一律不动（记录结束的重画）。
     */
    private suspend fun drawTrack(id: Long, zoom: ZoomPolicy) {
        val geometry = loadGeometry(id) ?: return
        renderLoaded(id, geometry, zoom)
    }

    /** 画一条已经读出来的轨迹；[geometry] 由调用方给，避免同一条轨迹读两遍。 */
    private suspend fun renderLoaded(id: Long, geometry: TrackGeometry, zoom: ZoomPolicy) {
        val points = geometry.points
        val fit = when (zoom) {
            ZoomPolicy.FORCE -> true
            ZoomPolicy.NEVER -> false
            ZoomPolicy.AUTO -> TrackViewport.needsZoom(points, currentViewpointOrNull())
        }
        // 先认账再画：地图侧抛异常（视图已销毁）时开关不能自己弹回去，日志里有记录（§7 E2）
        _state.update { it.copy(visibleIds = it.visibleIds + id) }
        try {
            mapRepository.showTrack(
                trackId = id.toString(),
                points = points.map { it.asGeoPoint() },
                levels = levelsFor(points),
                // 分段起点要一起交出去：库里那两个来源的点之间差着几公里，连起来是假线
                segmentStarts = points.map { it.startsSegment },
                fit = fit,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "重画轨迹叠加失败：%d", id)
        }
    }

    /** 清掉一条轨迹的层与开关；气泡指着它的话一起收掉。 */
    private suspend fun conceal(id: Long) {
        val hidingCallout = _state.value.callout?.trackId == id.toString()
        clearLayer(id)
        _state.update { state ->
            state.copy(
                visibleIds = state.visibleIds - id,
                callout = state.callout?.takeIf { it.trackId != id.toString() },
            )
        }
        if (hidingCallout) {
            clearPointHighlightQuietly()
        }
    }

    /** 关闭除正在记录那条以外的全部轨迹。 */
    private suspend fun hideOthersLocked() {
        val live = _state.value.recordingId
        val drop = _state.value.visibleIds - setOfNotNull(live)
        drop.forEach { clearLayer(it) }
        _state.update { state ->
            val keepCallout = state.callout?.takeIf { callout ->
                callout.trackId.toLongOrNull()?.let { it !in drop } ?: true
            }
            state.copy(visibleIds = state.visibleIds - drop, callout = keepCallout)
        }
    }

    /** 清一条轨迹的地图层；失败只记日志（与 A4.1 的“清叠加失败不打断界面”同一口径）。 */
    private suspend fun clearLayer(id: Long) {
        try {
            mapRepository.clearTrack(id.toString())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "清除轨迹叠加失败：%d", id)
        }
    }

    private suspend fun clearPointHighlightQuietly() {
        try {
            mapRepository.clearTrackPointHighlight()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "收掉轨迹点标志失败")
        }
    }

    /** 读一条轨迹；读不到时给一次性提示并返回 null（打不开一条轨迹不该改变地图现状，计划 E7）。 */
    private suspend fun loadGeometry(id: Long): TrackGeometry? =
        when (val result = loadUseCase.run(id)) {
            is TrackLoadResult.Loaded -> result.geometry
            is TrackLoadResult.Failed -> {
                _state.update { it.copy(message = UiText.Literal(result.error.userMessage())) }
                null
            }
        }

    /**
     * 当前视点；地图还没就绪或读取失败时给 null（调用方据此决定“缩放”）。
     *
     * 不把失败抛出去：视点只是“要不要顺手挪一下”的参考，读不到最多多缩放一次。
     */
    private suspend fun currentViewpointOrNull() = try {
        mapRepository.currentViewpoint()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Timber.w(e, "读取当前视点失败")
        null
    }

    /**
     * 每个点的速度色级。
     *
     * 分段起点上不拿上一点算速度（跨来源的位移不是速度）；映射色级前先过 3 点滑动均值，
     * 少了这一步同一条轨迹“记录中”与“重新打开”会像两条不同的轨迹。
     */
    private fun levelsFor(points: List<TrackPoint>): List<Int> {
        val speeds = points.indices.map { index ->
            val point = points[index]
            speedKmh(point, if (point.skipDistance) null else points.getOrNull(index - 1))
        }
        val smoother = SpeedSmoother(SPEED_SMOOTH_WINDOW)
        val smoothed = speeds.map { smoother.add(it) }
        val scale: SpeedScale = colorScale.scale(smoothed)
        return smoothed.map { colorScale.level(it, scale) }
    }

    /** 新记录开始：清掉去重用的“上一颗点时刻”，并把上一条轨迹的气泡收掉。 */
    private fun beginLiveOverlay() {
        lastAppendedTime = null
        dismissCallout()
    }

    /**
     * 所有会碰仓储的动作走同一个入口：统一置忙、兜底异常、复位忙标记。
     *
     * 兜底映射成 [TrackError.DatabaseFailed] 是因为这些操作最终都落在轨迹库上；地图侧的
     * 异常也会被这里接住，至少不会让按钮永久停在加载态。
     */
    private fun launchAction(block: suspend () -> Unit) {
        if (_state.value.busy) {
            return
        }
        scope.launch {
            _state.update { it.copy(busy = true) }
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "轨迹操作失败")
                _state.update { it.copy(error = TrackError.DatabaseFailed(e.message.orEmpty())) }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    private fun TrackSession.toRow(): TrackRowUi = TrackRowUi(
        id = id,
        name = name,
        startedText = formatTrackTime(startedAtUtc.toEpochMilli()),
        pointCount = stats.pointCount,
        distanceMeters = stats.distanceMeters,
        durationMillis = stats.durationMillis,
        unfinished = status == TrackStatus.RECORDING,
        // 少于两颗点是按 E4 刻意不生成文件的，不算“文件缺失”：否则列表会给一个永远
        // 重试成功的出口（retryGpx 对 <2 点直接返回失败）
        gpxMissing = status == TrackStatus.COMPLETED && gpxFile == null && stats.pointCount >= 2,
    )

    /**
     * 一个点的速度（km/h）：优先用库里/系统报的值，缺了就按相邻两点的位移与时间补算。
     *
     * 历史点与实时点共用同一条规则——两条路径算出不同的速度会让同一条轨迹在记录中与
     * 重新打开后颜色不一样。
     */
    private fun speedKmh(point: TrackPoint, previous: TrackPoint?): Double {
        val mps = point.speedMps ?: previous?.let { TrackMath.speedMps(it, point) }
        return (mps ?: 0.0) * MPS_TO_KMH
    }

    /** 画完一条轨迹之后，视点该怎么办。 */
    private enum class ZoomPolicy {
        /** 看得见就不动，看不见才缩放（列表里的开关、续记、导入）。 */
        AUTO,

        /** 无条件缩放（行菜单“缩放到这条轨迹”）。 */
        FORCE,

        /** 一律不动（记录结束后的重绘：停止那一刻视点不该跳）。 */
        NEVER,
    }

    private companion object {
        const val MPS_TO_KMH = 3.6

        /** 与计划里的 `SPEED_SMOOTH_POINTS` 一致：2 s 采样约 6 s 窗口，再长会把真实加减速抹平。 */
        const val SPEED_SMOOTH_WINDOW = 3

        /**
         * 记录中固定用的色级：0 就是色带最慢端的那个蓝色。
         *
         * 记录中不看速度上色，只有停止后才按最终分布重算（Q22A/Q23A）。
         */
        const val RECORDING_LEVEL = 0
    }
}
