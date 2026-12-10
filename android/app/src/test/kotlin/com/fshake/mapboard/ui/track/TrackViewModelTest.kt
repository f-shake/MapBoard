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
import com.fshake.mapboard.domain.repo.TrackHit
import com.fshake.mapboard.domain.repo.TrackImportResult
import com.fshake.mapboard.domain.repo.TrackLoadResult
import com.fshake.mapboard.domain.repo.TrackRepository
import com.fshake.mapboard.domain.repo.TrackShareResult
import com.fshake.mapboard.domain.repo.TrackStartResult
import com.fshake.mapboard.domain.repo.TrackStopResult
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
 * TrackViewModel 的状态机：初始加载、开始/停止/续记、未结束会话、显示开关、删除与跟随。
 *
 * 不需要 `runBlocking`：ViewModel 用的是 Unconfined 作用域，假仓储的 suspend 方法又都
 * 直接返回，公开方法一调用整条链就同步跑完（与 `FilesViewModelTest` 同一口径）。
 *
 * A13 起“看不看哪条轨迹”只有一根轴 `visibleIds`：这里断言的是“开关 ↔ 地图层调用”成对，
 * 不再有 `selectedId`。
 */
class TrackViewModelTest {

    @Test
    fun initialStateIsIdleWithNothingVisible() {
        val f = Fixture()

        val state = f.viewModel().state.value

        assertEquals(TrackSessionState.Idle, state.session)
        assertNull(state.stats, "空闲态没有实时统计")
        assertTrue(state.sessions.isEmpty())
        assertTrue(state.visibleIds.isEmpty())
        assertNull(state.leftover)
        assertFalse(state.busy)
        assertFalse(state.pendingStartBlocked)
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
    fun startShowsTheRecordingTrackWithoutClearingTheMap() {
        val f = Fixture()
        f.repository.recordingSession = trackSession(id = 3, status = TrackStatus.RECORDING)
        val vm = f.viewModel()

        vm.start()

        val state = vm.state.value
        assertTrue(state.session is TrackSessionState.Recording)
        assertEquals(1, f.repository.startCalls)
        assertTrue(f.launcher.started)
        // 记录中的那条自动成为“已显示”，但它不是列表里的一行，也不是“选中”
        assertEquals(setOf(3L), state.visibleIds)
        assertFalse(state.busy)
        // 开始新记录不清地图：多条轨迹可以同时显示，刚记录的这条只是新增一条
        assertEquals(0, f.map.clearTracksCalls, "开始记录不该把已经显示的其它轨迹一起关掉")
    }

    @Test
    fun startKeepsPreviouslyVisibleTracksOnTheMap() {
        val f = Fixture()
        f.repository.sessions = listOf(trackSession(id = 5, status = TrackStatus.COMPLETED))
        f.repository.loadResult = loadedGeometry(point(seq = 1, speedMps = 1.0), point(seq = 2, speedMps = 2.0))
        f.repository.recordingSession = trackSession(id = 3, status = TrackStatus.RECORDING)
        val vm = f.viewModel()
        vm.setVisible(5, true)

        vm.start()

        assertEquals(setOf(3L, 5L), vm.state.value.visibleIds, "记录中旧轨迹的开关仍是开着的")
        assertEquals(0, f.map.clearTracksCalls)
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
        f.repository.sessions = listOf(trackSession(id = 4, status = TrackStatus.COMPLETED))
        f.repository.loadResult = loadedGeometry(point(seq = 1, speedMps = 1.0), point(seq = 2, speedMps = 2.0))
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
        assertNull(vm.state.value.stats, "停止后抽屉里不再有实时统计")
        assertEquals(setOf(4L), vm.state.value.visibleIds, "刚记录的那条留在图上")
    }

    @Test
    fun stopRedrawsWithFinalColorsWithoutMovingTheViewpoint() {
        val f = Fixture()
        // 视点故意放在离这条轨迹很远的地方（0,0 附近）：重画**无条件**不该缩放。
        // 若哪天重画又走回“看不见就飞过去”的判定，这条会立刻变红——上一版用整个世界当视点，
        // needsZoom 恒为 false，无论怎么写都通过，等于没测
        f.map.viewpoint = MapViewExtent(0.0, 0.0, 1_000.0, 1_000.0, 102100, 3857)
        val active = trackSession(id = 4, status = TrackStatus.RECORDING)
        f.repository.recordingSession = active
        f.repository.sessions = listOf(trackSession(id = 4, status = TrackStatus.COMPLETED))
        f.repository.loadResult = loadedGeometry(
            point(seq = 1, speedMps = 1.0),
            point(seq = 2, speedMps = 3.0),
            point(seq = 3, speedMps = 5.0),
        )
        val vm = f.viewModel()
        vm.start()
        val before = f.map.shownTrackIds.size

        f.repository.stopResult = TrackStopResult.Stopped(
            session = active.copy(status = TrackStatus.COMPLETED, gpxFile = "x.gpx"),
            gpxWritten = true,
        )
        vm.stop()

        assertEquals(before + 1, f.map.shownTrackIds.size, "停止后要按最终速度分布重画一遍")
        assertFalse(f.map.shownFits.last(), "重画不该抢走视点，哪怕轨迹此刻不在屏幕里")
    }

    @Test
    fun stoppedTrackWithTooFewPointsLeavesTheMap() {
        val f = Fixture()
        val active = trackSession(id = 4, status = TrackStatus.RECORDING, pointCount = 1)
        f.repository.recordingSession = active
        f.repository.sessions = emptyList()
        f.repository.loadResult = loadedGeometry(point(seq = 1, speedMps = 1.0))
        val vm = f.viewModel()
        vm.start()

        f.repository.stopResult = TrackStopResult.Stopped(
            session = active.copy(status = TrackStatus.COMPLETED, gpxFile = null),
            gpxWritten = false,
        )
        vm.stop()

        // 一个点连不成线：会话被软删、也不该在图上留一个看不见的层与亮着的开关
        assertTrue(f.map.clearedTrackIds.contains("4"))
        assertTrue(vm.state.value.visibleIds.isEmpty())
        assertEquals(TrackError.NothingRecorded, vm.state.value.error)
    }

    @Test
    fun stopWithoutGpxDoesNotFabricateItsOwnMessage() {
        // 文件没生成成功这件事由仓储投递 TrackNotice.GpxPending（“可在列表里重试”），
        // 界面再自己拼一句“未生成文件”就会盖掉那条更具体的提示。
        val f = Fixture()
        val active = trackSession(id = 4, status = TrackStatus.RECORDING)
        f.repository.recordingSession = active
        f.repository.sessions = listOf(trackSession(id = 4, status = TrackStatus.COMPLETED))
        f.repository.loadResult = loadedGeometry(point(seq = 1, speedMps = 1.0), point(seq = 2, speedMps = 2.0))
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
        f.repository.sessions = emptyList()
        f.repository.loadResult = loadedGeometry(point(seq = 1, speedMps = 1.0))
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
        // 续记的那条此前作为“历史行”在列表里（带“未结束”标签）
        f.repository.sessions = listOf(leftover)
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
        assertEquals(setOf(11L), vm.state.value.visibleIds)
        assertTrue(
            vm.state.value.sessions.none { it.id == 11L },
            "续记之后它变成“正在记录”，列表里必须立刻少掉这一行（否则留着能点却无效的开关与菜单）",
        )
    }

    @Test
    fun resumeBringsTheReplayedStatsIntoThePanel() {
        // 仓储续记的顺序是“先发重放统计、再切 Recording”：统计收集器那一拍还以为没在记录，
        // 若不补一刀，抽屉会一直显示 0 点 / 0 m / 等待定位，直到下一颗点落库
        val f = Fixture()
        val leftover = trackSession(id = 11, status = TrackStatus.RECORDING, pointCount = 756)
        f.repository.unfinished = leftover
        f.repository.recordingSession = leftover
        f.repository.loadResult = TrackLoadResult.Loaded(
            TrackGeometry(points = emptyList(), stats = leftover.stats),
        )
        f.repository.stats.value = leftover.stats
        val vm = f.viewModel()

        vm.resume()

        assertEquals(756, vm.state.value.stats?.pointCount, "续记后面板要立刻显示重放出来的累计值")
    }

    @Test
    fun setVisibleLoadsAndShowsTheOverlay() {
        val f = Fixture()
        f.repository.loadResult = loadedGeometry(
            point(seq = 1, speedMps = 1.0),
            point(seq = 2, speedMps = 3.0),
            point(seq = 3, speedMps = 5.0),
        )
        val vm = f.viewModel()

        vm.setVisible(5, true)

        assertEquals(listOf("5"), f.map.shownTrackIds)
        assertEquals(3, f.map.shownTracks.single().first.size)
        assertEquals(3, f.map.shownTracks.single().second.size)
        assertEquals(setOf(5L), vm.state.value.visibleIds)
        // 视点还读不到（地图没就绪）时宁可缩放一次，也不要“勾上了什么都没看见”
        assertTrue(f.map.shownFits.single())
        assertEquals(0, f.map.clearTrackCalls, "打开叠加不该先清空地图")
    }

    @Test
    fun setVisibleKeepsTheViewpointWhenTheTrackIsAlreadyOnScreen() {
        val f = Fixture()
        f.map.viewpoint = WORLD_VIEWPOINT
        f.repository.loadResult = loadedGeometry(point(seq = 1, speedMps = 1.0), point(seq = 2, speedMps = 2.0))
        val vm = f.viewModel()

        vm.setVisible(5, true)

        assertFalse(f.map.shownFits.single(), "看得见就不该移动视点")
    }

    @Test
    fun setVisibleZoomsWhenTheTrackIsOffScreen() {
        val f = Fixture()
        f.map.viewpoint = MapViewExtent(0.0, 0.0, 1.0, 1.0, 102100, 3857)
        f.repository.loadResult = loadedGeometry(point(seq = 1, speedMps = 1.0), point(seq = 2, speedMps = 2.0))
        val vm = f.viewModel()

        vm.setVisible(5, true)

        assertTrue(f.map.shownFits.single(), "看不见就得飞过去")
    }

    @Test
    fun zoomToTrackForcesTheViewpointEvenWhenVisible() {
        val f = Fixture()
        f.map.viewpoint = WORLD_VIEWPOINT
        f.repository.loadResult = loadedGeometry(point(seq = 1, speedMps = 1.0), point(seq = 2, speedMps = 2.0))
        val vm = f.viewModel()
        vm.setVisible(5, true)

        vm.zoomToTrack(5)

        assertEquals(2, f.map.shownTrackIds.size)
        assertTrue(f.map.shownFits.last(), "菜单项是“去这条轨迹”，无论看不看得见都要缩放")
    }

    @Test
    fun setVisiblePassesSegmentStartsToOverlay() {
        val f = Fixture()
        f.repository.loadResult = loadedGeometry(
            point(seq = 1, speedMps = 1.0),
            point(seq = 2, speedMps = 3.0, startsSegment = true),
            point(seq = 3, speedMps = 5.0),
        )
        val vm = f.viewModel()

        vm.setVisible(5, true)

        assertEquals(listOf(false, true, false), f.map.shownSegmentStarts.single())
    }

    @Test
    fun setVisibleFalseClearsOnlyThatLayer() {
        val f = Fixture()
        f.repository.loadResult = loadedGeometry(point(seq = 1, speedMps = 1.0), point(seq = 2, speedMps = 2.0))
        val vm = f.viewModel()
        vm.setVisible(5, true)

        vm.setVisible(5, false)

        assertEquals(listOf("5"), f.map.clearedTrackIds)
        assertTrue(vm.state.value.visibleIds.isEmpty())
        assertEquals(0, f.map.clearTracksCalls, "单条开关不该走“关闭全部”")
    }

    @Test
    fun theRecordingTrackCanNeverBeHidden() {
        val f = Fixture()
        f.repository.recordingSession = trackSession(id = 8, status = TrackStatus.RECORDING)
        val vm = f.viewModel()
        vm.start()

        vm.setVisible(8, false)

        assertEquals(setOf(8L), vm.state.value.visibleIds)
        assertTrue(f.map.clearedTrackIds.isEmpty(), "正在记录的那条没有开关，也不许被关掉")
    }

    @Test
    fun hideAllClearsEveryTrackAndTheSwitches() {
        val f = Fixture()
        f.repository.loadResult = loadedGeometry(point(seq = 1, speedMps = 1.0), point(seq = 2, speedMps = 2.0))
        val vm = f.viewModel()
        vm.setVisible(5, true)

        vm.hideAll()

        assertEquals(1, f.map.clearTracksCalls, "关闭全部轨迹要走 clearTracks")
        assertTrue(vm.state.value.visibleIds.isEmpty())
        val message = vm.state.value.message
        assertTrue(message is UiText.Literal)
        assertEquals(TrackNotice.Hidden.userMessage(), (message as UiText.Literal).value)
    }

    @Test
    fun hideOthersKeepsOnlyTheRecordingTrack() {
        val f = Fixture()
        f.repository.sessions = listOf(trackSession(id = 5, status = TrackStatus.COMPLETED))
        f.repository.loadResult = loadedGeometry(point(seq = 1, speedMps = 1.0), point(seq = 2, speedMps = 2.0))
        f.repository.recordingSession = trackSession(id = 8, status = TrackStatus.RECORDING)
        val vm = f.viewModel()
        vm.setVisible(5, true)
        vm.start()

        vm.hideOthers()

        assertEquals(setOf(8L), vm.state.value.visibleIds)
        assertEquals(listOf("5"), f.map.clearedTrackIds, "只清历史那条，不碰正在记录的")
        assertEquals(0, f.map.clearTracksCalls)
    }

    @Test
    fun acceptedPointIsAppendedWhileAnotherTrackIsShown() {
        // 记录中打开别的轨迹也不能让实时线停下来：地图侧一条轨迹一层，点不会混
        val f = Fixture()
        f.repository.sessions = listOf(trackSession(id = 5, status = TrackStatus.COMPLETED))
        f.repository.loadResult = loadedGeometry(point(seq = 1, speedMps = 1.0), point(seq = 2, speedMps = 2.0))
        f.repository.recordingSession = trackSession(id = 8, status = TrackStatus.RECORDING)
        val vm = f.viewModel()
        vm.start()
        vm.setVisible(5, true)

        f.repository.acceptedPoint.value = point(seq = 1, speedMps = 2.0)

        assertEquals(listOf("8"), f.map.appendedTrackIds)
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
        assertEquals(1, vm.state.value.stats?.pointCount, "记录中的面板数字来自实时统计")
    }

    @Test
    fun rawMarkerSamplesNeverReachOverlay() {
        // 原始采样里有被采点策略丢掉的点（另一个来源在几千公里外的假点、静止漂移）：
        // 拿它画线会画出一条不存在的长线
        val f = Fixture()
        f.repository.recordingSession = trackSession(id = 8, status = TrackStatus.RECORDING)
        val vm = f.viewModel()
        vm.start()

        f.repository.marker.value = sample(latitude = 37.42, longitude = -122.08, speedMps = 0.0)

        assertTrue(f.map.appendedPoints.isEmpty(), "未落库的原始采样不能进叠加层")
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
    fun deleteRemovesTheLayerAndTheSwitch() {
        val f = Fixture()
        f.repository.sessions = listOf(trackSession(id = 5, status = TrackStatus.COMPLETED))
        f.repository.loadResult = loadedGeometry(point(seq = 1, speedMps = 1.0), point(seq = 2, speedMps = 2.0))
        val vm = f.viewModel()
        vm.setVisible(5, true)

        vm.delete(5)

        assertTrue(f.map.clearedTrackIds.contains("5"), "删掉的那条不能把线留在图上")
        assertTrue(vm.state.value.visibleIds.isEmpty())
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
    fun reopeningTheListDropsSwitchesForTracksThatAreGone() {
        val f = Fixture()
        f.repository.sessions = listOf(trackSession(id = 5, status = TrackStatus.COMPLETED))
        f.repository.loadResult = loadedGeometry(point(seq = 1, speedMps = 1.0), point(seq = 2, speedMps = 2.0))
        val vm = f.viewModel()
        vm.setVisible(5, true)

        // 库里那条没了（别处删掉、或库被重建）：开关不能一直亮着，否则“关闭全部”永远在
        f.repository.sessions = emptyList()
        vm.onOpened()

        assertTrue(vm.state.value.visibleIds.isEmpty())
        assertTrue(f.map.clearedTrackIds.contains("5"))
    }

    @Test
    fun importGpxShowsTheImportedTrack() {
        val f = Fixture()
        f.repository.importResult = TrackImportResult.Imported(sessionId = 9, name = "从别处来的", pointCount = 3)
        f.repository.loadResult = loadedGeometry(
            point(seq = 1, speedMps = 1.0),
            point(seq = 2, speedMps = 2.0),
            point(seq = 3, speedMps = 3.0),
        )
        val vm = f.viewModel()

        vm.importGpx("content://doc/1")

        assertEquals(listOf("9"), f.map.shownTrackIds)
        assertEquals(setOf(9L), vm.state.value.visibleIds)
        assertNotNull(vm.state.value.message, "导入完成要告诉用户导进了什么")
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

    @Test
    fun toggleFollowFlipsState() {
        val vm = Fixture().viewModel()

        assertFalse(vm.state.value.follow)
        vm.toggleFollow()
        assertTrue(vm.state.value.follow)
        vm.toggleFollow()
        assertFalse(vm.state.value.follow)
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
    fun showPointInfoPublishesCalloutForTheHitTrack() {
        val f = Fixture()
        val vm = f.viewModel()
        f.repository.pointInfoResult = pointInfo()

        vm.showPointInfo(trackId = "1", pointIndex = 3)

        val callout = vm.state.value.callout
        assertNotNull(callout)
        assertEquals(421, callout!!.info.seq, "气泡里必须是命中那颗点的详情")
        assertEquals("1", callout.trackId, "气泡要记住自己属于哪条轨迹")
        assertEquals(1L to 3, f.repository.pointInfoCalls.single())
    }

    @Test
    fun hidingTheTrackClosesItsCallout() {
        val f = Fixture()
        f.repository.loadResult = loadedGeometry(point(seq = 1, speedMps = 1.0), point(seq = 2, speedMps = 2.0))
        val vm = f.viewModel()
        f.repository.pointInfoResult = pointInfo()
        vm.setVisible(1, true)
        vm.showPointInfo("1", 0)
        assertNotNull(vm.state.value.callout)

        vm.setVisible(1, false)

        assertNull(vm.state.value.callout, "叠加被清掉后气泡指向的点已经不存在")
    }

    @Test
    fun hidingAnotherTrackKeepsTheOpenCallout() {
        val f = Fixture()
        f.repository.loadResult = loadedGeometry(point(seq = 1, speedMps = 1.0), point(seq = 2, speedMps = 2.0))
        val vm = f.viewModel()
        f.repository.pointInfoResult = pointInfo()
        vm.setVisible(1, true)
        vm.setVisible(2, true)
        vm.showPointInfo("1", 0)

        vm.setVisible(2, false)

        assertNotNull(vm.state.value.callout, "关掉 B 不该顺手关掉 A 的气泡")
    }

    @Test
    fun missingPointInfoLeavesStateWithoutCallout() {
        val f = Fixture()
        val vm = f.viewModel()
        f.repository.pointInfoResult = null

        vm.showPointInfo("1", 99)

        assertNull(vm.state.value.callout, "查不到点只是不弹气泡，不是错误")
    }

    @Test
    fun rowsCarryTheDurationTheListDisplays() {
        // 列表行现在显示“整条轨迹的用时”而不是 GPX 大小（2026-12-10 用户要求）：
        // 这个数字必须来自会话统计，不能是界面自己拿开始/结束时间另算一套
        val f = Fixture()
        val vm = f.viewModel()
        f.repository.sessions = listOf(
            trackSession(1, TrackStatus.COMPLETED).copy(
                stats = TrackStats.Empty.copy(pointCount = 286, durationMillis = 1_180_000L),
            ),
        )

        vm.onOpened()

        assertEquals(1_180_000L, vm.state.value.sessions.single().durationMillis)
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

/** 覆盖整个 Web Mercator 世界的视野：用它断言“已经看得见，不用缩放”。 */
private val WORLD_VIEWPOINT = MapViewExtent(
    xmin = -20_037_508.0,
    ymin = -20_037_508.0,
    xmax = 20_037_508.0,
    ymax = 20_037_508.0,
    wkid = 102100,
    latestWkid = 3857,
)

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
    var importResult: TrackImportResult = TrackImportResult.Failed(TrackError.LoadFailed("test"))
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

    override suspend fun importGpx(uri: String): TrackImportResult = importResult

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

    /** 每次 [showTrack] 的 `fit`：显示开关不该抢视点，靠它断言。 */
    val shownFits = mutableListOf<Boolean>()

    val appendedPoints = mutableListOf<Pair<GeoPoint, Int>>()
    val appendedSegments = mutableListOf<Boolean>()
    val shownTrackIds = mutableListOf<String>()
    val appendedTrackIds = mutableListOf<String>()

    /** 被清掉的轨迹 id：多条同时显示时，“清 A 不能顺手清 B”靠它断言。 */
    val clearedTrackIds = mutableListOf<String>()
    var clearTrackCalls = 0
    var clearTracksCalls = 0

    /** 当前视点；null = 地图还没就绪（`TrackViewport` 会要求缩放）。 */
    var viewpoint: MapViewExtent? = null

    /** 被标为“点中”的轨迹点；[clearedHighlights] 是收掉标志的次数。 */
    val highlightedPoints = mutableListOf<Pair<String, Int>>()
    var clearedHighlights = 0

    override suspend fun showTrack(
        trackId: String,
        points: List<GeoPoint>,
        levels: List<Int>,
        segmentStarts: List<Boolean>,
        fit: Boolean,
    ): Boolean {
        shownTrackIds += trackId
        shownTracks += points to levels
        shownSegmentStarts += segmentStarts
        shownFits += fit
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
        clearedTrackIds += trackId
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

    override suspend fun currentViewpoint(): MapViewExtent? = viewpoint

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

/** 一条“能读出来”的轨迹；`drawTrack` 会读点、算色级再交给地图。 */
private fun loadedGeometry(vararg points: TrackPoint): TrackLoadResult =
    TrackLoadResult.Loaded(TrackGeometry(points = points.toList(), stats = TrackStats.Empty.copy(pointCount = points.size)))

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
