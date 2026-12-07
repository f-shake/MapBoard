package com.fshake.mapboard.ui.track

import com.fshake.mapboard.R
import com.fshake.mapboard.contract.layers.MapViewExtent
import com.fshake.mapboard.data.track.TrackServiceLauncher
import com.fshake.mapboard.domain.error.TrackError
import com.fshake.mapboard.domain.error.TrackNotice
import com.fshake.mapboard.domain.model.BarometerState
import com.fshake.mapboard.domain.model.GeoPoint
import com.fshake.mapboard.domain.model.GnssSnapshot
import com.fshake.mapboard.domain.model.LayerEntry
import com.fshake.mapboard.domain.model.LayerId
import com.fshake.mapboard.domain.model.LocationSample
import com.fshake.mapboard.domain.model.MapSettings
import com.fshake.mapboard.domain.model.ProjectState
import com.fshake.mapboard.domain.model.TrackGeometry
import com.fshake.mapboard.domain.model.TrackPoint
import com.fshake.mapboard.domain.model.TrackPointInfo
import com.fshake.mapboard.domain.model.TrackSession
import com.fshake.mapboard.domain.model.TrackSessionState
import com.fshake.mapboard.domain.model.TrackStats
import com.fshake.mapboard.domain.model.TrackStatus
import com.fshake.mapboard.domain.repo.ExportTarget
import com.fshake.mapboard.domain.repo.FollowMode
import com.fshake.mapboard.domain.repo.IdentifyHit
import com.fshake.mapboard.domain.repo.MapRepository
import com.fshake.mapboard.domain.repo.SettingsRepository
import com.fshake.mapboard.domain.repo.TrackDeleteResult
import com.fshake.mapboard.domain.repo.TrackExportResult
import com.fshake.mapboard.domain.repo.TrackFinishResult
import com.fshake.mapboard.domain.repo.TrackImportResult
import com.fshake.mapboard.domain.repo.TrackHit
import com.fshake.mapboard.domain.repo.TrackLoadResult
import com.fshake.mapboard.domain.repo.TrackShareResult
import com.fshake.mapboard.domain.repo.TrackRepository
import com.fshake.mapboard.domain.repo.TrackStartResult
import com.fshake.mapboard.domain.repo.TrackStopResult
import com.fshake.mapboard.domain.track.ProfileAxis
import com.fshake.mapboard.ui.UiText
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * TrackViewModel 的状态机：初始加载、开始/停止/续记、未结束会话、叠加、删除与跟随。
 *
 * 不需要 `runBlocking`：ViewModel 用的是 Unconfined 作用域，假仓储的 suspend 方法又都
 * 直接返回，公开方法一调用整条链就同步跑完（与 `FilesViewModelTest` 同一口径）。
 */
class TrackViewModelTest {

    @Test
    fun initialStateIsIdleWithEmptyList() {
        val f = Fixture()

        val state = f.viewModel().state.value

        assertEquals(TrackSessionState.Idle, state.session)
        assertNull(state.stats)
        assertTrue(state.sessions.isEmpty())
        assertNull(state.selectedId)
        assertNull(state.leftover)
        assertFalse(state.busy)
        assertFalse(state.pendingStartBlocked)
        assertEquals(6, state.legend.size, "图例固定 6 个取样色块")
        assertNull(state.legendRange, "没有速度样本时不显示两端 km/h")
        assertFalse(f.launcher.started)
    }

    @Test
    fun unfinishedSessionBecomesLeftover() {
        val f = Fixture()
        f.repository.unfinished = trackSession(id = 7, status = TrackStatus.RECORDING, pointCount = 812)
        f.repository.sessions = listOf(f.repository.unfinished!!)

        val leftover = f.viewModel().state.value.leftover

        assertNotNull(leftover)
        assertEquals(7L, leftover!!.id)
        assertEquals(812, leftover.pointCount)
        assertTrue(leftover.unfinished)
    }

    @Test
    fun startupPromptFlagsLeftoverSession() {
        // D11：进地图页就查一次，用户不必先进轨迹抽屉才知道有半截轨迹
        val f = Fixture()
        f.repository.unfinished = trackSession(id = 9, status = TrackStatus.RECORDING, pointCount = 12)
        f.repository.sessions = listOf(f.repository.unfinished!!)
        val vm = f.viewModel()

        vm.promptLeftoverAtStartup()

        assertTrue(vm.state.value.leftoverPrompt)
        assertEquals(9L, vm.state.value.leftover?.id)
    }


    @Test
    fun dismissingStartupPromptKeepsLeftover() {
        val f = Fixture()
        f.repository.unfinished = trackSession(id = 9, status = TrackStatus.RECORDING)
        f.repository.sessions = listOf(f.repository.unfinished!!)
        val vm = f.viewModel()
        vm.promptLeftoverAtStartup()

        vm.dismissLeftoverPrompt()

        assertFalse(vm.state.value.leftoverPrompt)
        assertEquals(9L, vm.state.value.leftover?.id)
    }

    @Test
    fun resumeTrackByIdDelegatesToRepository() {
        // D3 续记：界面按行点“继续记录”时必须带上那一行的 id，
        // 而不是去续“最后一个未结束会话”（仓库里那条分支走的是 resume()）
        val f = Fixture()
        f.repository.resumeResult = TrackStartResult.Started
        val vm = f.viewModel()

        vm.resumeTrack(42L)

        assertEquals(1, f.repository.resumeByIdCalls, "应按 id 续记一次")
    }

    @Test
    fun startSuccessMovesToRecordingAndLaunchesService() {
        val f = Fixture()
        f.repository.recordingSession = trackSession(id = 3, status = TrackStatus.RECORDING)
        val vm = f.viewModel()

        vm.start()

        val state = vm.state.value
        assertTrue(state.session is TrackSessionState.Recording)
        assertEquals(1, f.repository.startCalls)
        assertTrue(f.launcher.started)
        assertEquals(3L, state.selectedId)
        assertFalse(state.busy)
        // 开始新记录不再清地图：多条轨迹可以同时显示，刚记录的这条只是新增一条
        assertEquals(0, f.map.clearTracksCalls, "开始记录不该把已经显示的其它轨迹一起关掉")
    }

    @Test
    fun startWithLeftoverOnlyAsksForDecision() {
        val f = Fixture()
        f.repository.unfinished = trackSession(id = 9, status = TrackStatus.RECORDING)
        val vm = f.viewModel()

        vm.start()

        assertTrue(vm.state.value.pendingStartBlocked)
        assertEquals(0, f.repository.startCalls)
        assertFalse(f.launcher.started)
    }

    @Test
    fun stopMovesToIdleAndStopsService() {
        val f = Fixture()
        val active = trackSession(id = 4, status = TrackStatus.RECORDING)
        f.repository.recordingSession = active
        val vm = f.viewModel()
        vm.start()

        f.repository.stopResult = TrackStopResult.Stopped(
            session = active.copy(status = TrackStatus.COMPLETED, gpxFile = "20261205-143012.gpx"),
            gpxWritten = true,
        )
        vm.stop()

        assertEquals(TrackSessionState.Idle, vm.state.value.session)
        assertEquals(1, f.repository.stopCalls)
        assertTrue(f.launcher.stopped)
        assertFalse(vm.state.value.follow)
    }

    @Test
    fun stopWithoutGpxDoesNotFabricateItsOwnMessage() {
        // 文件没生成成功这件事由仓储投递 TrackNotice.GpxPending（“可在列表里重试”），
        // 界面再自己拼一句“未生成文件”就会盖掉那条更具体的提示。
        val f = Fixture()
        val active = trackSession(id = 4, status = TrackStatus.RECORDING)
        f.repository.recordingSession = active
        val vm = f.viewModel()
        vm.start()

        f.repository.stopResult = TrackStopResult.Stopped(
            session = active.copy(status = TrackStatus.COMPLETED, gpxFile = null),
            gpxWritten = false,
        )
        vm.stop()

        assertNull(vm.state.value.message, "提示只该由仓储那条一次性提示给")
        assertNull(vm.state.value.error)
    }

    @Test
    fun stopWithTooFewPointsAsksForNothingRecorded() {
        // 0/1 颗点连不成轨迹：仓储不生成文件，界面要按 E4 说清楚，而不是让列表里多一条空轨迹
        val f = Fixture()
        val active = trackSession(id = 4, status = TrackStatus.RECORDING, pointCount = 1)
        f.repository.recordingSession = active
        val vm = f.viewModel()
        vm.start()

        f.repository.stopResult = TrackStopResult.Stopped(
            session = active.copy(status = TrackStatus.COMPLETED, gpxFile = null),
            gpxWritten = false,
        )
        vm.stop()

        assertEquals(TrackError.NothingRecorded, vm.state.value.error)
    }

    @Test
    fun resumeUsesResumePathAndClearsLeftover() {
        val f = Fixture()
        val leftover = trackSession(id = 11, status = TrackStatus.RECORDING)
        f.repository.unfinished = leftover
        f.repository.recordingSession = leftover
        f.repository.loadResult = TrackLoadResult.Loaded(
            TrackGeometry(points = emptyList(), stats = leftover.stats),
        )
        val vm = f.viewModel()

        vm.resume()

        assertEquals(1, f.repository.resumeCalls)
        assertEquals(0, f.repository.startCalls)
        assertTrue(vm.state.value.session is TrackSessionState.Recording)
        assertTrue(f.launcher.started)
        assertNull(vm.state.value.leftover)
    }

    @Test
    fun selectLoadsTrackAndShowsOverlay() {
        val f = Fixture()
        f.repository.loadResult = TrackLoadResult.Loaded(
            TrackGeometry(
                points = listOf(
                    point(seq = 1, speedMps = 1.0),
                    point(seq = 2, speedMps = 3.0),
                    point(seq = 3, speedMps = 5.0),
                ),
                stats = TrackStats.Empty.copy(pointCount = 3, distanceMeters = 100.0),
            ),
        )
        val vm = f.viewModel()

        vm.select(5)

        assertEquals(1, f.map.shownTracks.size)
        assertEquals(3, f.map.shownTracks.single().first.size)
        assertEquals(3, f.map.shownTracks.single().second.size)
        assertEquals(5L, vm.state.value.selectedId)
        assertNotNull(vm.state.value.legendRange)
        assertEquals(3, vm.state.value.stats?.pointCount)
        assertEquals(0, f.map.clearTrackCalls, "打开叠加不该先清空地图")
    }

    @Test
    fun hideTrackClearsOverlayAndSelection() {
        val f = Fixture()
        val vm = f.viewModel()
        vm.select(5)

        vm.hideTrack()

        assertEquals(1, f.map.clearTracksCalls, "关闭全部轨迹要走 clearTracks")
        assertNull(vm.state.value.selectedId)
        val message = vm.state.value.message
        assertTrue(message is UiText.Literal)
        assertEquals(TrackNotice.Hidden.userMessage(), (message as UiText.Literal).value)
    }

    @Test
    fun deleteRecordingSessionIsRejected() {
        val f = Fixture()
        f.repository.recordingSession = trackSession(id = 6, status = TrackStatus.RECORDING)
        val vm = f.viewModel()
        vm.start()

        vm.delete(6)

        assertTrue(f.repository.deleteCalls.isEmpty(), "正在记录的会话不能落删")
        val message = vm.state.value.message
        assertTrue(message is UiText.Res)
        assertEquals(R.string.track_delete_recording, (message as UiText.Res).id)
        assertTrue(vm.state.value.session is TrackSessionState.Recording)
    }

    @Test
    fun toggleFollowFlipsState() {
        val vm = Fixture().viewModel()

        assertFalse(vm.state.value.follow)
        vm.toggleFollow()
        assertTrue(vm.state.value.follow)
        vm.toggleFollow()
        assertFalse(vm.state.value.follow)
    }

    @Test
    fun recordingAppendsAcceptedPointsWithSingleColorLevel() {
        val f = Fixture()
        f.repository.recordingSession = trackSession(id = 8, status = TrackStatus.RECORDING)
        val vm = f.viewModel()
        vm.start()

        val accepted = point(seq = 1, speedMps = 2.0)
        f.repository.acceptedPoint.value = accepted

        assertEquals(1, f.map.appendedPoints.size)
        val appended = f.map.appendedPoints.single()
        assertEquals(accepted.latitude, appended.first.latitude, 1e-9)
        assertEquals(accepted.longitude, appended.first.longitude, 1e-9)
        // 记录中不按速度上色（Q22A/Q23A）：所有点都用同一个最慢端色级
        assertEquals(0, appended.second, "记录中的点一律用同一个色级")
        assertFalse(f.map.appendedSegments.single(), "同一分段内不该断线")

        f.repository.stats.value = TrackStats.Empty.copy(pointCount = 1, currentSpeedMps = 2.0)
        assertNull(vm.state.value.legendRange, "记录中不显示速度图例")
    }

    @Test
    fun rawMarkerSamplesNeverReachOverlay() {
        // 原始采样里有被采点策略丢掉的点（另一个来源在几千公里外的假点、静止漂移）：
        // 拿它画线会画出一条不存在的长线，拿它算速度会把图例两端顶到几百万（实测过）。
        val f = Fixture()
        f.repository.recordingSession = trackSession(id = 8, status = TrackStatus.RECORDING)
        val vm = f.viewModel()
        vm.start()

        f.repository.marker.value = sample(latitude = 37.42, longitude = -122.08, speedMps = 0.0)

        assertTrue(f.map.appendedPoints.isEmpty(), "未落库的原始采样不能进叠加层")
        assertNull(vm.state.value.legendRange, "未落库的采样不该污染速度分布")
    }

    @Test
    fun recordingBreaksOverlayAtSegmentStart() {
        val f = Fixture()
        f.repository.recordingSession = trackSession(id = 8, status = TrackStatus.RECORDING)
        val vm = f.viewModel()
        vm.start()

        f.repository.acceptedPoint.value = point(seq = 1, speedMps = 1.4, startsSegment = true)

        assertTrue(f.map.appendedSegments.single(), "换了定位来源的那个点要另起一段")
    }

    @Test
    fun selectPassesSegmentStartsToOverlay() {
        val f = Fixture()
        f.repository.loadResult = TrackLoadResult.Loaded(
            TrackGeometry(
                points = listOf(
                    point(seq = 1, speedMps = 1.0),
                    point(seq = 2, speedMps = 3.0, startsSegment = true),
                    point(seq = 3, speedMps = 5.0),
                ),
                stats = TrackStats.Empty.copy(pointCount = 3),
            ),
        )
        val vm = f.viewModel()

        vm.select(5)

        assertEquals(listOf(false, true, false), f.map.shownSegmentStarts.single())
    }

    @Test
    fun formatTrackTimeUsesGivenZone() {
        val millis = Instant.parse("2025-12-05T02:12:34Z").toEpochMilli()

        assertEquals("12-05 10:12", formatTrackTime(millis, ZoneId.of("Asia/Shanghai")))
        assertEquals("12-05 02:12", formatTrackTime(millis, ZoneId.of("UTC")))
    }

    @Test
    fun locationPermissionDeniedFallsIntoFinePermissionError() {
        val f = Fixture()
        val vm = f.viewModel()

        vm.onLocationPermissionDenied()

        // E1 的落点：界面据这个错误决定“去设置”按钮与文案，不能变成一个泛化的数据库错误
        assertEquals(TrackError.FinePermissionMissing, vm.state.value.error)
        assertEquals(0, f.repository.startCalls, "没权限时不该已经开了记录")
        assertFalse(f.launcher.started, "没权限时不该起前台服务")
        assertFalse(vm.state.value.busy)
    }

    @Test
    fun notificationDeniedKeepsRecordingAndTellsUser() {
        val f = Fixture()
        f.repository.recordingSession = trackSession(id = 3, status = TrackStatus.RECORDING)
        val vm = f.viewModel()
        vm.start()

        vm.onNotificationDenied()

        // 通知被拒只是“看不到常驻通知”，记录照常（§7 E9）
        assertTrue(vm.state.value.session is TrackSessionState.Recording)
        assertTrue(f.launcher.started)
        val message = vm.state.value.message
        assertNotNull(message, "要告诉用户看不到通知，否则会以为记录没开始")
        assertEquals(UiText.Literal(TrackNotice.NotificationDenied.userMessage()), message)
    }

    @Test
    fun exportReportsSuccessAndFailureAsOneShotMessages() {
        val f = Fixture()
        val vm = f.viewModel()

        f.repository.exportResult = TrackExportResult.Exported
        vm.export(5, "content://doc/1")
        assertEquals(UiText.Literal(TrackNotice.Exported.userMessage()), vm.state.value.message)
        assertNull(vm.state.value.error, "导出成功不该留下错误")

        vm.dismissMessage()
        f.repository.exportResult = TrackExportResult.Failed(TrackError.ExportFailed("磁盘满"))
        vm.export(5, "content://doc/1")

        // 失败不需要用户做决定（换个位置重试即可），走一次性提示而不是对话框
        assertNull(vm.state.value.error, "导出失败不该弹对话框")
        assertEquals(UiText.Literal(TrackError.ExportFailed("磁盘满").userMessage()), vm.state.value.message)
    }

    @Test
    fun retryGpxIsIgnoredForRowsThatAreNotMissingAFile() {
        val f = Fixture()
        // 文件已经生成：菜单里本来就不给“重试生成”，VM 也该直接忽略
        f.repository.sessions = listOf(trackSession(id = 5, status = TrackStatus.COMPLETED))
        val vm = f.viewModel()

        vm.retryGpx(5)

        assertTrue(f.repository.retryCalls.isEmpty(), "文件已存在时不该真的去重试")
    }

    @Test
    fun retryGpxRefreshesListAfterSuccess() {
        val f = Fixture()
        f.repository.sessions = listOf(
            trackSession(id = 5, status = TrackStatus.COMPLETED, pointCount = 3, gpxFile = null),
        )
        val vm = f.viewModel()
        assertTrue(vm.state.value.sessions.single().gpxMissing, "夹具应是“缺文件”的行")

        vm.retryGpx(5)

        assertEquals(listOf(5L), f.repository.retryCalls)
        assertNull(vm.state.value.error, "重试成功不该报错")
    }

    @Test
    fun finishLeftoverFinalizesAndRefreshes() {
        val f = Fixture()
        f.repository.unfinished = trackSession(id = 9, status = TrackStatus.RECORDING)
        f.repository.sessions = listOf(f.repository.unfinished!!)
        val vm = f.viewModel()

        vm.finishLeftover()

        assertEquals(1, f.repository.finishCalls)
        assertNull(vm.state.value.leftover, "定稿后不该再把它当成未结束会话")
    }

    @Test
    fun exportIsIgnoredWhileAnotherActionIsRunning() {
        val f = Fixture()
        f.repository.sessions = listOf(trackSession(id = 5, status = TrackStatus.COMPLETED))
        val vm = f.viewModel()
        // 在 delete 内部（此时 VM 正忙）回调一次 export：按钮没禁用时用户连点就是这个场景，
        // 第二次操作必须被丢掉，否则一次点击会变成两次导出
        f.repository.onDelete = {
            f.repository.exportResult = TrackExportResult.Exported
            vm.export(5, "content://doc/1")
        }

        vm.delete(5)

        assertNull(vm.state.value.message, "忙的时候发起的导出要被忽略，不能弹出“已导出”")
    }

    // ---- 点轨迹气泡 / 列表大小 / 卫星气压（A4.1） ----

    private fun pointInfo(seq: Int = 421) = TrackPointInfo(
        seq = seq,
        timeUtc = Instant.parse("2026-12-05T06:40:12Z"),
        speedMps = 1.5,
        altitudeMeters = 12.3,
        accuracyMeters = 5f,
        distanceMeters = 1_240.0,
    )

    @Test
    fun showPointInfoPublishesCalloutForSelectedSession() {
        val f = Fixture()
        val vm = f.viewModel()
        f.repository.pointInfoResult = pointInfo()
        vm.select(1)

        vm.showPointInfo(trackId = "1", pointIndex = 3)

        val callout = vm.state.value.callout
        assertNotNull(callout)
        assertEquals(421, callout!!.info.seq, "气泡里必须是命中那颗点的详情")
        assertEquals(1L to 3, f.repository.pointInfoCalls.single())
    }

    @Test
    fun calloutIsClearedWhenTrackIsHidden() {
        val f = Fixture()
        val vm = f.viewModel()
        f.repository.pointInfoResult = pointInfo()
        vm.select(1)
        vm.showPointInfo("1", 0)
        assertNotNull(vm.state.value.callout)

        vm.hideTrack()

        assertNull(vm.state.value.callout, "叠加被清掉后气泡指向的点已经不存在")
    }

    @Test
    fun missingPointInfoLeavesStateWithoutCallout() {
        val f = Fixture()
        val vm = f.viewModel()
        f.repository.pointInfoResult = null
        vm.select(1)

        vm.showPointInfo("1", 99)

        assertNull(vm.state.value.callout, "查不到点只是不弹气泡，不是错误")
    }

    @Test
    fun rowsCarryGpxBytesFromRepository() {
        val f = Fixture()
        val vm = f.viewModel()
        f.repository.sessions = listOf(
            trackSession(1, TrackStatus.COMPLETED).copy(gpxBytes = 3_939L),
            trackSession(2, TrackStatus.COMPLETED).copy(gpxFile = null, gpxBytes = null),
        )

        vm.onOpened()

        val rows = vm.state.value.sessions.associateBy { it.id }
        assertEquals(3_939L, rows.getValue(1).gpxBytes)
        assertNull(rows.getValue(2).gpxBytes, "没有文件的行走显示横线，而不是 0 B")
    }

    @Test
    fun gnssAndBarometerStatesAreMirrored() {
        val f = Fixture()
        val vm = f.viewModel()

        f.repository.gnss.value = GnssSnapshot(satellitesInView = 12, satellitesInFix = 9)
        f.repository.barometer.value = BarometerState(
            pressureHpa = 1013.2,
            deltaMeters = -1.5,
            timeUtc = Instant.parse("2026-12-05T06:40:12Z"),
        )

        assertEquals(9, vm.state.value.gnss?.satellitesInFix)
        assertEquals(1013.2, vm.state.value.barometer!!.pressureHpa, 1e-6)
        assertEquals(-1.5, vm.state.value.barometer!!.deltaMeters, 1e-6)
    }

    @Test
    fun recordingSessionIsNotListed() {
        // 用户 2026-12-07 裁决：正在记录的那条不进列表——它的数字在记录区，
        // 列表里再出现一次既重复，又让人以为能把它当历史轨迹点详情
        val f = Fixture()
        f.repository.recordingSession = trackSession(id = 8, status = TrackStatus.RECORDING)
        f.repository.sessions = listOf(
            trackSession(id = 8, status = TrackStatus.RECORDING),
            trackSession(id = 5, status = TrackStatus.COMPLETED),
        )
        val vm = f.viewModel()

        vm.start()

        assertTrue(
            vm.state.value.sessions.none { it.id == 8L },
            "记录中的会话不该出现在列表里，实际 ${vm.state.value.sessions.map { it.id }}",
        )
        assertEquals(listOf(5L), vm.state.value.sessions.map { it.id }, "已结束的照常列出")
    }

}

/** 一套互相独立的测试替身，每个用例各建一份，避免用例之间串状态。 */
private class Fixture {
    val repository = FakeTrackRepository()
    val launcher = FakeTrackServiceLauncher()
    val map = FakeMapRepository()
    val settings = FakeSettingsRepository()

    fun viewModel() = TrackViewModel(repository, launcher, map, settings)
}

/** 设置替身：只用到“速度单位”这一个读值。 */
private class FakeSettingsRepository(
    initial: MapSettings = MapSettings.DEFAULT,
) : SettingsRepository {

    override val settings = MutableStateFlow(initial)

    override suspend fun load() = Unit

    override suspend fun update(transform: (MapSettings) -> MapSettings) {
        settings.value = transform(settings.value)
    }
}

private class FakeTrackServiceLauncher : TrackServiceLauncher {

    var started = false
    var stopped = false
    var startResult = true

    override fun start(): Boolean {
        started = true
        return startResult
    }

    override fun stop() {
        stopped = true
    }
}

private class FakeTrackRepository : TrackRepository {

    override val session = MutableStateFlow<TrackSessionState>(TrackSessionState.Idle)
    override val stats = MutableStateFlow<TrackStats?>(null)
    override val marker = MutableStateFlow<LocationSample?>(null)
    override val acceptedPoint = MutableStateFlow<TrackPoint?>(null)
    override val notice = MutableStateFlow<TrackNotice?>(null)
    override val gnss = MutableStateFlow<GnssSnapshot?>(null)
    override val barometer = MutableStateFlow<BarometerState?>(null)

    /** 点轨迹查详情：默认 null（相当于没这个点）。 */
    var pointInfoResult: TrackPointInfo? = null
    val pointInfoCalls = mutableListOf<Pair<Long, Int>>()

    var recordingSession: TrackSession = trackSession(id = 1, status = TrackStatus.RECORDING)
    var sessions: List<TrackSession> = emptyList()
    var unfinished: TrackSession? = null

    var startResult: TrackStartResult = TrackStartResult.Started
    var stopResult: TrackStopResult = TrackStopResult.Nothing
    var resumeResult: TrackStartResult = TrackStartResult.Started
    var finishResult: TrackFinishResult? = null
    var loadResult: TrackLoadResult = TrackLoadResult.Loaded(TrackGeometry(emptyList(), TrackStats.Empty))
    var deleteResult: TrackDeleteResult = TrackDeleteResult.Deleted
    var exportResult: TrackExportResult = TrackExportResult.Exported
    var retryResult: TrackFinishResult? = null
    val retryCalls = mutableListOf<Long>()

    var startCalls = 0
    var stopCalls = 0
    var resumeCalls = 0
    var resumeByIdCalls = 0
    var finishCalls = 0
    val deleteCalls = mutableListOf<Long>()
    val loadCalls = mutableListOf<Long>()

    /** 给“忙的时候再点一次”这类重入用例留的注入点。 */
    var onDelete: (() -> Unit)? = null

    override suspend fun start(): TrackStartResult {
        startCalls += 1
        if (startResult == TrackStartResult.Started) {
            session.value = TrackSessionState.Recording(recordingSession, resumed = false)
        }
        return startResult
    }

    override suspend fun stop(): TrackStopResult {
        stopCalls += 1
        if (stopResult is TrackStopResult.Stopped) {
            session.value = TrackSessionState.Idle
        }
        return stopResult
    }

    override suspend fun resume(id: Long): TrackStartResult {
        resumeByIdCalls += 1
        return resume()
    }

    override suspend fun resume(): TrackStartResult {
        resumeCalls += 1
        if (resumeResult == TrackStartResult.Started) {
            session.value = TrackSessionState.Recording(
                recordingSession.copy(status = TrackStatus.RECORDING, endedAtUtc = null),
                resumed = true,
            )
        }
        return resumeResult
    }

    override suspend fun finishLeftover(): TrackFinishResult {
        finishCalls += 1
        return finishResult ?: TrackFinishResult.Finished(
            session = recordingSession.copy(status = TrackStatus.COMPLETED),
            gpxWritten = true,
        )
    }

    override fun dismissNotice() {
        notice.value = null
    }

    override fun postNotice(notice: TrackNotice) {
        this.notice.value = notice
    }

    override suspend fun retryGpx(id: Long): TrackFinishResult {
        retryCalls += id
        return retryResult ?: TrackFinishResult.Finished(
            session = recordingSession.copy(status = TrackStatus.COMPLETED),
            gpxWritten = true,
        )
    }

    override suspend fun list(): List<TrackSession> = sessions

    override suspend fun load(id: Long): TrackLoadResult {
        loadCalls += id
        return loadResult
    }

    override suspend fun delete(id: Long): TrackDeleteResult {
        deleteCalls += id
        onDelete?.invoke()
        return deleteResult
    }

    override suspend fun export(id: Long, target: ExportTarget): TrackExportResult = exportResult

    override suspend fun findUnfinished(): TrackSession? = unfinished

    override suspend fun pointInfo(sessionId: Long, pointIndex: Int): TrackPointInfo? {
        pointInfoCalls += sessionId to pointIndex
        return pointInfoResult
    }

    var shareResult: TrackShareResult = TrackShareResult.Ready(
        uri = "content://test/1.gpx",
        fileName = "1.gpx",
        mimeType = "application/gpx+xml",
    )

    override suspend fun share(id: Long): TrackShareResult = shareResult

    override suspend fun importGpx(uri: String): TrackImportResult =
        TrackImportResult.Failed(TrackError.LoadFailed("test"))

    override suspend fun onServiceStopped() = Unit
}

/**
 * 地图替身：只记录轨迹叠加相关调用，其余方法抛 [NotImplementedError]。
 *
 * 抛而不是返回默认值，是为了将来 ViewModel 误调别的画图方法时能被用例立刻发现。
 */
private class FakeMapRepository : MapRepository {

    val shownTracks = mutableListOf<Pair<List<GeoPoint>, List<Int>>>()
    val shownSegmentStarts = mutableListOf<List<Boolean>>()
    val appendedPoints = mutableListOf<Pair<GeoPoint, Int>>()
    val appendedSegments = mutableListOf<Boolean>()
    val shownTrackIds = mutableListOf<String>()
    val appendedTrackIds = mutableListOf<String>()
    var clearTrackCalls = 0
    var clearTracksCalls = 0

    /** 被标为“点中”的轨迹点；[clearedHighlights] 是收掉标志的次数。 */
    val highlightedPoints = mutableListOf<Pair<String, Int>>()
    var clearedHighlights = 0

    override suspend fun showTrack(
        trackId: String,
        points: List<GeoPoint>,
        levels: List<Int>,
        segmentStarts: List<Boolean>,
    ): Boolean {
        shownTrackIds += trackId
        shownTracks += points to levels
        shownSegmentStarts += segmentStarts
        return true
    }

    override suspend fun appendTrackPoint(
        trackId: String,
        point: GeoPoint,
        level: Int,
        newSegment: Boolean,
    ) {
        appendedTrackIds += trackId
        appendedPoints += point to level
        appendedSegments += newSegment
    }

    override suspend fun highlightTrackPoint(trackId: String, pointIndex: Int): Boolean {
        highlightedPoints += trackId to pointIndex
        return true
    }

    override suspend fun clearTrackPointHighlight() {
        clearedHighlights += 1
    }

    override suspend fun clearTrack(trackId: String) {
        clearTrackCalls += 1
    }

    override suspend fun clearTracks() {
        clearTracksCalls += 1
    }

    override val followEnabled = MutableStateFlow(false)

    override suspend fun loadLayers(state: ProjectState): List<LayerEntry> = unsupported()

    override fun setLayerVisible(id: LayerId, visible: Boolean) = unsupported()

    override suspend fun applyLayerOrder(ids: List<LayerId>) = unsupported()

    override fun setSymbolColor(id: LayerId, argb: Int, key: String?) = unsupported()

    override fun setLabels(id: LayerId, enabled: Boolean, field: String?, fontSize: Double?) = unsupported()

    override fun layerInfo(id: LayerId): com.fshake.mapboard.contract.layers.LayerInfo? = null

    override suspend fun zoomToLayer(id: LayerId): Boolean = unsupported()

    override suspend fun zoomToVisibleLayers(): Boolean = unsupported()

    override suspend fun zoomToViewpoint(extent: MapViewExtent): Boolean = unsupported()

    override suspend fun zoomBy(factor: Double): Boolean = unsupported()

    override fun setMaxScale(value: Double) = unsupported()

    override suspend fun identify(xDp: Float, yDp: Float): IdentifyHit? = unsupported()

    override suspend fun identifyTrack(xDp: Float, yDp: Float): TrackHit? = unsupported()

    override fun setFollowMode(mode: FollowMode) = unsupported()

    override suspend fun locateFeature(layerId: LayerId, objectId: Long): IdentifyHit? = unsupported()

    override suspend fun removeLayer(id: LayerId): Boolean = unsupported()

    override suspend fun selectFeatures(layerId: LayerId, where: String?): Int = unsupported()

    override fun clearSelection() = unsupported()

    override suspend fun currentViewpoint(): MapViewExtent? = unsupported()

    override fun clear() = unsupported()

    private fun unsupported(): Nothing = throw NotImplementedError("轨迹界面不该调用这个方法")
}

/** 一条会话；记录中不给结束时间，已完成给文件（[gpxFile] 为 null 表示没生成成功）。 */
private fun trackSession(
    id: Long,
    status: TrackStatus,
    pointCount: Int = 10,
    gpxFile: String? = "20261205-143012.gpx",
): TrackSession = TrackSession(
    id = id,
    name = "20261205-143012",
    startedAtUtc = Instant.parse("2026-12-05T06:30:12Z"),
    endedAtUtc = if (status == TrackStatus.COMPLETED) Instant.parse("2026-12-05T06:42:12Z") else null,
    status = status,
    stats = TrackStats.Empty.copy(
        pointCount = pointCount,
        distanceMeters = 1_520.0,
        durationMillis = 754_000L,
    ),
    gpxFile = gpxFile,
)

private fun point(seq: Int, speedMps: Double, startsSegment: Boolean = false): TrackPoint = TrackPoint(
    seq = seq,
    latitude = 29.8 + seq * 0.0001,
    longitude = 121.5 + seq * 0.0001,
    altitudeMeters = 10.0,
    accuracyMeters = 5f,
    speedMps = speedMps,
    timeUtc = Instant.parse("2026-12-05T06:30:12Z").plusSeconds(seq.toLong() * 2),
    startsSegment = startsSegment,
)

private fun sample(
    latitude: Double,
    longitude: Double,
    speedMps: Double?,
): LocationSample = LocationSample(
    latitude = latitude,
    longitude = longitude,
    altitudeMeters = 10.0,
    accuracyMeters = 5f,
    speedMps = speedMps,
    bearingDegrees = 0.0,
    timeUtc = Instant.parse("2026-12-05T06:30:14Z"),
    provider = "gps",
)






