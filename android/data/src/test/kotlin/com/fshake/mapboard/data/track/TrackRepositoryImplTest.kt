package com.fshake.mapboard.data.track

import android.content.ContextWrapper
import com.fshake.mapboard.domain.AppDispatchers
import com.fshake.mapboard.domain.error.TrackError
import com.fshake.mapboard.domain.error.TrackNotice
import com.fshake.mapboard.domain.model.BarometerReading
import com.fshake.mapboard.domain.model.GnssSnapshot
import com.fshake.mapboard.domain.model.LocationSample
import com.fshake.mapboard.domain.model.MapSettings
import com.fshake.mapboard.domain.model.TrackPoint
import com.fshake.mapboard.domain.model.TrackSession
import com.fshake.mapboard.domain.model.TrackSessionState
import com.fshake.mapboard.domain.model.TrackStats
import com.fshake.mapboard.domain.model.TrackStatus
import com.fshake.mapboard.domain.repo.BarometerSource
import com.fshake.mapboard.domain.repo.GnssMonitor
import com.fshake.mapboard.domain.repo.LocationAvailability
import com.fshake.mapboard.domain.repo.LocationSource
import com.fshake.mapboard.domain.repo.SettingsRepository
import com.fshake.mapboard.domain.repo.TrackDeleteResult
import com.fshake.mapboard.domain.repo.TrackFinishResult
import com.fshake.mapboard.domain.repo.TrackStartResult
import com.fshake.mapboard.domain.repo.TrackStopResult
import com.fshake.mapboard.domain.repo.TrackStore
import com.fshake.mapboard.domain.track.TrackStatsAccumulator
import java.io.File
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/**
 * 记录编排的纯 JVM 单测。
 *
 * 定位用可控的假 [LocationSource]、库用内存假 [TrackStore]，只有路径与 GPX 写出用真实现
 * （`@TempDir`）：这样断言的是“会话编排、过滤、统计重算、状态流转”，而不是 SQL 或文件系统。
 * 调度器全部用 [Dispatchers.Unconfined]，让“发一个采样”在测试线程上同步处理完，
 * 避免靠 `delay` 猜时序。
 */
class TrackRepositoryImplTest {

    @TempDir
    lateinit var filesDir: File

    private lateinit var paths: TrackPaths

    private val dispatchers = AppDispatchers(
        io = Dispatchers.Unconfined,
        default = Dispatchers.Unconfined,
        main = Dispatchers.Unconfined,
    )

    @BeforeEach
    fun setUp() {
        paths = TrackPaths(filesDir)
    }

    @Test
    fun startCreatesSessionAndEntersRecording() = runBlocking {
        val store = FakeTrackStore()
        val repository = repository(store = store)

        assertEquals(TrackStartResult.Started, repository.start())

        val state = recordingState(repository)
        assertFalse(state.resumed, "首次开始不是续记")
        val created = store.sessions.values.single()
        assertEquals(created.id, state.session.id)
        assertEquals(TrackStatus.RECORDING, created.status)
        assertTrue(created.name.isNotBlank(), "会话名同时是 GPX 基名，不能为空")
        assertEquals(created.startedAtUtc, state.session.startedAtUtc)
    }

    @Test
    fun startTwiceReturnsAlreadyRecording() = runBlocking {
        val store = FakeTrackStore()
        val repository = repository(store = store)

        assertEquals(TrackStartResult.Started, repository.start())
        assertEquals(TrackStartResult.AlreadyRecording, repository.start())

        assertEquals(1, store.sessions.size, "重复开始不应创建第二条会话")
    }

    @Test
    fun startFailsWhenLocationServicesAreDisabled() = runBlocking {
        val store = FakeTrackStore()
        val repository = repository(
            location = FakeLocationSource(LocationAvailability.AllDisabled),
            store = store,
        )

        val result = repository.start()

        assertTrue(result is TrackStartResult.Failed, "定位全关时必须失败，实际 $result")
        assertEquals(TrackError.LocationServicesOff, (result as TrackStartResult.Failed).error)
        assertTrue(repository.session.value is TrackSessionState.Idle)
        assertTrue(store.sessions.isEmpty(), "失败时不应留下空会话")
    }

    @Test
    fun startFailsWhenNoProviderExists() = runBlocking {
        val repository = repository(
            location = FakeLocationSource(LocationAvailability.NoProvider),
        )

        val result = repository.start()

        assertTrue(result is TrackStartResult.Failed, "没有 provider 时必须失败，实际 $result")
        assertEquals(TrackError.NoLocationProvider, (result as TrackStartResult.Failed).error)
        assertTrue(repository.session.value is TrackSessionState.Idle)
    }

    @Test
    fun filterDropsSamplesThatAreTooClose() = runBlocking {
        val location = FakeLocationSource()
        val store = FakeTrackStore()
        val repository = repository(location = location, store = store)
        repository.start()

        location.emit(sample(30.0, 120.0, BASE_TIME))
        location.emit(sample(30.00005, 120.0, BASE_TIME.plusMillis(5_000)))
        // 紧跟上一点的 1 米级抖动：2 秒内、距离 < 10 米，应被采点策略丢弃
        val jitter = sample(30.00006, 120.0, BASE_TIME.plusMillis(6_000))
        location.emit(jitter)
        awaitMarker(repository, jitter)

        val stored = store.pointsOf(sessionId(repository))
        // 恰好 1 颗：写成 `in 1..2` 的话，采点策略回归、把 1 米级抖动也收进去时仍然通过，
        // 而这条用例名的意思正是“这种抖动不许落库”
        assertEquals(1, stored.size, "3 个采样应只落第 1 颗，实际 ${stored.size}")
    }

    @Test
    fun markerFollowsEveryRawSampleEvenWhenFiltered() = runBlocking {
        val location = FakeLocationSource()
        val store = FakeTrackStore()
        val repository = repository(location = location, store = store)
        repository.start()

        location.emit(sample(30.0, 120.0, BASE_TIME))
        location.emit(sample(30.00005, 120.0, BASE_TIME.plusMillis(5_000)))
        val filtered = sample(30.00006, 120.0, BASE_TIME.plusMillis(6_000))
        location.emit(filtered)
        awaitMarker(repository, filtered)

        assertEquals(filtered, repository.marker.value, "蓝点应显示最后一个原始采样")
        assertEquals(
            1,
            store.pointsOf(sessionId(repository)).size,
            "这个采样本身不应落库（只剩第 1 颗），marker 仍要更新",
        )
    }

    @Test
    fun acceptedPointPublishesStoredPointsAndSplitsSegmentFlags() = runBlocking {
        val location = FakeLocationSource()
        val store = FakeTrackStore()
        val repository = repository(location = location, store = store)
        repository.start()

        location.emit(sample(30.0, 120.0, BASE_TIME))
        location.emit(sample(30.00005, 120.0, BASE_TIME.plusMillis(5_000)))
        // gps 断供 20 秒后 network 接手：坐标几乎没动，但这是真正的来源切换。
        // 这一颗要跳过距离（两个来源的锚点不可比），但**不该断线**——两点只差几米，
        // 断线会在轨迹上留一个没有理由的洞（v4 的拆分，见 TrackSegmentFlagsTest）。
        val switched = sample(30.00005, 120.0, BASE_TIME.plusMillis(25_000), provider = "network")
        location.emit(switched)
        awaitMarker(repository, switched)

        val stored = store.pointsOf(sessionId(repository))
        assertEquals(stored.last(), repository.acceptedPoint.value, "叠加层只该拿到真的落库的点")
        val last = repository.acceptedPoint.value
        assertTrue(last?.skipDistance == true, "换了来源的点要跳过距离")
        assertFalse(last?.startsSegment == true, "换来源但两点很近，不应在图上断线")
    }

    @Test
    fun stopRecomputesStatsFromStoreAndWritesGpx() = runBlocking {
        val location = FakeLocationSource()
        val store = FakeTrackStore()
        val repository = repository(location = location, store = store)
        repository.start()
        fiveMovingSamples().forEach { location.emit(it) }
        awaitPointCount(repository, 5)

        val result = repository.stop()

        assertTrue(result is TrackStopResult.Stopped, "停止应返回 Stopped，实际 $result")
        val stopped = result as TrackStopResult.Stopped
        assertTrue(stopped.gpxWritten, "写文件成功时 gpxWritten 应为真")
        assertEquals(5, store.pointsOf(stopped.session.id).size, "5 个点都应落库")
        assertEquals(
            store.pointsOf(stopped.session.id).size,
            stopped.session.stats.pointCount,
            "定稿统计必须与库里的点数一致",
        )
        assertEquals(5, repository.stats.value?.pointCount, "面板保留最终统计")
        assertTrue(repository.session.value is TrackSessionState.Idle)

        val completed = store.sessions.getValue(stopped.session.id)
        assertEquals(TrackStatus.COMPLETED, completed.status)
        assertNotNull(completed.endedAtUtc, "定稿必须补结束时间")
        assertNotNull(completed.gpxFile, "文件写出后应回填文件名")
        assertTrue(paths.gpxFile(completed.name).isFile, "GPX 文件应落在 tracks 目录")
    }

    @Test
    fun stopWithoutAnyPointStillReturnsStopped() = runBlocking {
        val store = FakeTrackStore()
        val repository = repository(store = store)
        repository.start()

        val result = repository.stop()

        assertTrue(result is TrackStopResult.Stopped, "0 点停止不是错误，实际 $result")
        val stopped = result as TrackStopResult.Stopped
        assertEquals(0, stopped.session.stats.pointCount)
        assertEquals(0, repository.stats.value?.pointCount)
        assertTrue(repository.session.value is TrackSessionState.Idle)
        // <2 点不生成 GPX 是硬规则（见 AGENTS.md 与 MIN_POINTS_FOR_GPX）：
        // 早先这里拿实现返回的两个字段互相印证，等于没断言任何外部可判定的期望
        assertFalse(stopped.gpxWritten, "0 点不该生成 GPX")
        assertNull(stopped.session.gpxFile, "0 点不该回填文件名")
        // 用户 2026-12-06 反馈“0 个点也生成了 gpx”：旧版本可能已经把文件留在盘上，
        // 收尾时要把同名残留删掉，否则列表里那条空轨迹仍然显示有文件、还能被分享出去
        assertFalse(paths.gpxFile(stopped.session.name).exists(), "0 点不该在 tracks/ 留下 GPX")
        // 同一轮反馈（A7.3 第 1 条）：空会话本身也不该留在历史里——停止即软删
        assertTrue(
            store.deletedAt.containsKey(stopped.session.id),
            "0 点会话应被软删，否则历史列表里会多一条 `0 点 · 0 m`",
        )
    }

    @Test
    fun listDropsEmptyCompletedSessionsButKeepsRealOnes() = runBlocking {
        val store = FakeTrackStore()
        // 存量污染：旧版本留下的 COMPLETED + 0 点会话，以及一条正常的、一条未完成的
        val emptyId = store.createSession("20261206-163430", BASE_TIME)
        store.finishSession(emptyId, BASE_TIME.plusMillis(2_000), TrackStats.Empty)
        val realId = store.createSession("20261206-143644", BASE_TIME.plusMillis(10_000))
        repeat(2) { index ->
            store.appendPoint(
                realId,
                point(index + 1, 30.0 + index * 0.0001, BASE_TIME.plusMillis(10_000L + index * 2_000)),
            )
        }
        // 正常会话：点数 2，远高于 MIN_POINTS_FOR_GPX，不该被清
        store.finishSession(realId, BASE_TIME.plusMillis(30_000), TrackStats.Empty.copy(pointCount = 2))
        val recordingId = store.createSession("20261206-170000", BASE_TIME.plusMillis(60_000))
        val repository = repository(store = store)

        val listed = repository.list()

        assertEquals(listOf(recordingId, realId), listed.map { it.id }, "空会话不该出现在列表里")
        assertTrue(store.deletedAt.containsKey(emptyId), "空会话应被软删")
        assertFalse(
            store.deletedAt.containsKey(recordingId),
            "记录中的会话是“崩溃留下的未完成”，要留给用户续记，不能当空会话清掉",
        )
    }

    @Test
    fun resumeByIdReopensFinishedSession() = runBlocking {
        // 用户点了历史轨迹那一行的“继续记录”：会话已 completed、文件也生成过，
        // 续记前必须先把它改回 recording 并清 ended_at，否则停止时会二次定稿
        val store = FakeTrackStore()
        val sessionId = store.createSession("20261205-141500", BASE_TIME)
        repeat(2) { index ->
            store.appendPoint(
                sessionId,
                point(index + 1, 30.0 + index * 0.0001, BASE_TIME.plusMillis(index * 2_000L)),
            )
        }
        store.finishSession(sessionId, BASE_TIME.plusMillis(10_000), TrackStats.Empty)
        store.attachGpxFile(sessionId, "20261205-141500.gpx", BASE_TIME.plusMillis(10_000))
        val repository = repository(store = store)

        assertEquals(TrackStartResult.Started, repository.resume(sessionId))

        val reopened = store.session(sessionId)
        assertEquals(TrackStatus.RECORDING, reopened?.status, "续记必须把状态改回 recording")
        assertEquals(null, reopened?.endedAtUtc, "续记必须清掉结束时间")
        assertEquals(2, repository.stats.value?.pointCount, "统计从库里的点重放")
    }

    @Test
    fun resumeByIdFailsWhenSessionMissing() = runBlocking {
        val repository = repository()

        val result = repository.resume(999L)

        assertEquals(TrackStartResult.Failed(TrackError.LeftoverMissing), result)
    }

    @Test
    fun resumeContinuesUnfinishedSession() = runBlocking {
        val store = FakeTrackStore()
        val location = FakeLocationSource()
        val sessionId = store.createSession("20261205-140000", BASE_TIME)
        repeat(3) { index ->
            store.appendPoint(
                sessionId,
                point(index + 1, 30.0 + index * 0.0001, BASE_TIME.plusMillis(index * 2_000L)),
            )
        }
        val repository = repository(location = location, store = store)
        // 未结束会话在库里，界面先看到它；续记沿用同一个 id 与文件名
        assertEquals(sessionId, repository.findUnfinished()?.id)

        assertEquals(TrackStartResult.Started, repository.resume())

        val state = recordingState(repository)
        assertTrue(state.resumed, "续记必须标记 resumed")
        assertEquals(sessionId, state.session.id)
        assertEquals(3, repository.stats.value?.pointCount, "统计应从库里的点重放")

        // 续记时过滤器也是新的：第一颗只作确认，第二颗才落库
        location.emit(sample(30.0005, 120.0, BASE_TIME.plusMillis(60_000)))
        location.emit(sample(30.0006, 120.0, BASE_TIME.plusMillis(62_000)))
        awaitPointCount(repository, 4)

        val points = store.pointsOf(sessionId)
        assertEquals(4, points.size, "续记应接着写同一会话")
        assertEquals(4, points.last().seq, "seq 必须接着库里最大值递增")
    }

    @Test
    fun deleteRejectsSessionThatIsBeingRecorded() = runBlocking {
        val store = FakeTrackStore()
        val repository = repository(store = store)
        repository.start()
        val recordingId = sessionId(repository)

        val result = repository.delete(recordingId)

        assertTrue(result is TrackDeleteResult.Failed, "记录中的会话不能删，实际 $result")
        val error = (result as TrackDeleteResult.Failed).error
        assertTrue(error is TrackError.DatabaseFailed, "应复用现成错误类型，实际 $error")
        assertTrue(store.deletedAt.isEmpty(), "被拒绝时不能动删除标记")
    }

    @Test
    fun deleteRemovesCompletedSessionAndPrivateGpx() = runBlocking {
        val store = FakeTrackStore()
        val name = "20261205-101500"
        val sessionId = store.createSession(name, BASE_TIME)
        store.finishSession(
            sessionId,
            BASE_TIME.plusMillis(600_000),
            TrackStats.Empty.copy(pointCount = 0),
        )
        paths.ensureTracksDir()
        val gpx = paths.gpxFile(name)
        gpx.writeText("<gpx version=\"1.1\"/>")
        assertTrue(gpx.isFile, "准备一份私有 GPX")
        val repository = repository(store = store)

        assertEquals(TrackDeleteResult.Deleted, repository.delete(sessionId))

        assertNotNull(store.deletedAt[sessionId], "软删应置位 deleted_at")
        assertFalse(gpx.exists(), "私有 GPX 应随会话一起删掉")
    }

    @Test
    fun retryGpxRegeneratesMissingFileWithoutTouchingStatus() = runBlocking {
        val store = FakeTrackStore()
        val name = "20261205-120000"
        val sessionId = store.createSession(name, BASE_TIME)
        val points = listOf(
            point(1, 30.0, BASE_TIME),
            point(2, 30.0001, BASE_TIME.plusMillis(2_000)),
        )
        points.forEach { store.appendPoint(sessionId, it) }
        val accumulator = TrackStatsAccumulator(BASE_TIME)
        var seededStats = TrackStats.Empty
        points.forEach { seededStats = accumulator.add(it) }
        val endedAt = BASE_TIME.plusMillis(600_000)
        store.finishSession(sessionId, endedAt, seededStats)
        val repository = repository(store = store)
        assertNull(repository.notice.value)

        val result = repository.retryGpx(sessionId)

        assertTrue(result is TrackFinishResult.Finished, "应重生成成功，实际 $result")
        val finished = result as TrackFinishResult.Finished
        assertTrue(finished.gpxWritten, "重试成功时 gpxWritten 应为真")
        assertEquals(2, finished.session.stats.pointCount, "统计按库里的点重算")
        val completed = store.sessions.getValue(sessionId)
        assertEquals(TrackStatus.COMPLETED, completed.status, "重试不改会话状态")
        assertEquals(endedAt, completed.endedAtUtc, "结束时间不应被改写")
        assertNotNull(completed.gpxFile, "应回填文件到会话行")
        assertTrue(paths.gpxFile(name).isFile, "文件应重新出现在 tracks 目录")
    }

    @Test
    fun retryGpxWriteFailureKeepsSessionAndPostsPendingNotice() = runBlocking {
        val store = FakeTrackStore()
        val name = "20261205-121500"
        val sessionId = store.createSession(name, BASE_TIME)
        // 两颗点：少于两颗按 E4 不生成文件，走不到“写失败”这条路径
        store.appendPoint(sessionId, point(1, 30.0, BASE_TIME))
        store.appendPoint(sessionId, point(2, 30.0001, BASE_TIME.plusMillis(2_000)))
        store.finishSession(sessionId, BASE_TIME.plusMillis(10_000), TrackStats.Empty)
        // 非空目录占住目标名：删不掉也改不了名，稳定复现“磁盘/目标不可写”
        paths.ensureTracksDir()
        val blocker = paths.gpxFile(name)
        assertTrue(blocker.mkdirs(), "准备目标占位目录")
        File(blocker, "keep.txt").writeText("x")
        val repository = repository(store = store)

        val result = repository.retryGpx(sessionId)

        assertTrue(result is TrackFinishResult.Finished, "写文件失败不是会话失败，实际 $result")
        val finished = result as TrackFinishResult.Finished
        assertFalse(finished.gpxWritten, "写文件失败时 gpxWritten 应为假")
        assertEquals(TrackNotice.GpxPending, repository.notice.value, "应提示可重试")
        assertNull(store.sessions.getValue(sessionId).gpxFile, "失败时不应回填文件名")
    }

    @Test
    fun retryGpxMissingSessionReturnsLeftoverMissing() = runBlocking {
        val repository = repository()

        val result = repository.retryGpx(999L)

        assertEquals(TrackFinishResult.Failed(TrackError.LeftoverMissing), result)
    }

    @Test
    fun stopAndServiceStopAreIdempotent() = runBlocking {
        val location = FakeLocationSource()
        val store = FakeTrackStore()
        val repository = repository(location = location, store = store)
        repository.start()
        // 至少两颗点才会生成文件，这个用例要断言“只写出一份 GPX”。第一颗只作确认样本，
        // 所以要多给一颗才能落到两个点。
        location.emit(sample(30.0, 120.0, BASE_TIME))
        location.emit(sample(30.0001, 120.0, BASE_TIME.plusMillis(2_000)))
        location.emit(sample(30.0002, 120.0, BASE_TIME.plusMillis(4_000)))
        awaitPointCount(repository, 2)
        val recordingId = sessionId(repository)

        val first = repository.stop()
        assertTrue(first is TrackStopResult.Stopped, "第一次停止应完成收尾，实际 $first")
        val afterFirstStop = store.sessions.getValue(recordingId)

        // 上层真实顺序：stop() → launcher.stop() → 服务 onDestroy() → onServiceStopped()
        assertEquals(TrackStopResult.Nothing, repository.stop(), "Idle 下再点停止是空操作")
        repository.onServiceStopped()
        assertEquals(TrackStopResult.Nothing, repository.stop(), "服务销毁后的停止也应是空操作")

        assertEquals(afterFirstStop, store.sessions.getValue(recordingId), "已完成会话不应被二次改写")
        val written = paths.tracksDir.listFiles()
            ?.count { it.isFile && it.name.endsWith(TrackPaths.GPX_SUFFIX) } ?: 0
        assertEquals(1, written, "只应有一份 GPX，重复收尾会写出第二份")
    }

    @Test
    fun finishLeftoverCompletesUnfinishedSession() = runBlocking {
        val store = FakeTrackStore()
        val sessionId = store.createSession("20261205-130000", BASE_TIME)
        store.appendPoint(sessionId, point(1, 30.0, BASE_TIME))
        store.appendPoint(sessionId, point(2, 30.0001, BASE_TIME.plusMillis(2_000)))
        val repository = repository(store = store)

        val result = repository.finishLeftover()

        assertTrue(result is TrackFinishResult.Finished, "应结束并生成，实际 $result")
        val finished = result as TrackFinishResult.Finished
        assertTrue(finished.gpxWritten, "结束未完成会话时应写出 GPX")
        assertEquals(2, finished.session.stats.pointCount, "统计应从库里的点重算")
        assertTrue(repository.session.value is TrackSessionState.Idle)
        val completed = store.sessions.getValue(sessionId)
        assertEquals(TrackStatus.COMPLETED, completed.status)
        assertTrue(paths.gpxFile(completed.name).isFile)
    }

    @Test
    fun noticeCanBePostedAndDismissed() {
        val repository = repository()

        repository.postNotice(TrackNotice.GpxPending)
        assertEquals(TrackNotice.GpxPending, repository.notice.value)

        repository.dismissNotice()
        assertNull(repository.notice.value)
    }

    @Test
    fun startRefusesWhenAnotherRecordingSessionIsAlreadyInStore() = runBlocking {
        val store = FakeTrackStore()
        // 崩溃遗留：库里有 status=RECORDING 的会话，而界面还没来得及加载它（或加载失败过）
        store.createSession("20261205-100000", BASE_TIME)
        val repository = repository(store = store)

        val result = repository.start()

        assertTrue(result is TrackStartResult.Failed, "库里已有未结束会话时不该开新记录，实际 $result")
        val error = (result as TrackStartResult.Failed).error
        assertTrue(error is TrackError.LeftoverExists, "应明确告诉用户还有一条未结束的轨迹，实际 $error")
        assertEquals(1, store.sessions.size, "同一时间只能有一条 recording 会话")
    }

    @Test
    fun resumeMarksFirstAcceptedPointAsSegmentStart() = runBlocking {
        val store = FakeTrackStore()
        // 崩溃遗留的会话：崩溃前已经落了两个点
        val leftoverId = store.createSession("20261205-100000", BASE_TIME)
        store.points.getValue(leftoverId).apply {
            add(point(1, 30.0, BASE_TIME))
            add(point(2, 30.0001, BASE_TIME.plusMillis(2_000)))
        }
        val location = FakeLocationSource()
        val repository = repository(location = location, store = store)

        assertEquals(TrackStartResult.Started, repository.resume())
        // 崩溃期间设备已经走远：这一段位移绝不能算成里程（第一颗仍是确认点，不落库）
        location.emit(sample(30.5, 120.0, BASE_TIME.plusMillis(600_000)))
        val accepted = sample(30.5001, 120.0, BASE_TIME.plusMillis(602_000))
        location.emit(accepted)
        awaitMarker(repository, accepted)

        val stored = store.pointsOf(leftoverId)
        assertTrue(stored.last().startsSegment, "续记后的第一颗落库点必须标成分段起点，否则里程会虚增")
        assertEquals(3, stored.size, "续记要接着库里的点往后排")
    }

    // ---- 气压 / GNSS / 点详情（A4.1） ----

    @Test
    fun freshPressureReadingIsAttachedToAcceptedPoint() = runBlocking {
        val store = FakeTrackStore()
        val barometer = FakeBarometerSource()
        val location = FakeLocationSource()
        val repository = repository(location = location, store = store, barometer = barometer)

        assertEquals(TrackStartResult.Started, repository.start())
        barometer.emit(1013.25, BASE_TIME.plusMillis(500))
        fiveMovingSamples().forEach { location.emit(it) }
        // 6 颗采样在 Unconfined 下会一次性处理完，点数可能已经到 5：等“至少 1 个”而不是“恰好 1 个”
        awaitAtLeastOnePoint(repository)

        val point = store.pointsOf(sessionId(repository)).first()
        assertEquals(1013.25, point.pressureHpa!!, 1e-6)
        assertEquals(0.0, point.pressureDeltaMeters!!, 1e-6, "第一个带气压的点就是基准，高差为 0")
    }

    @Test
    fun stalePressureReadingIsNotAttached() = runBlocking {
        val store = FakeTrackStore()
        val barometer = FakeBarometerSource()
        val location = FakeLocationSource()
        val repository = repository(location = location, store = store, barometer = barometer)

        assertEquals(TrackStartResult.Started, repository.start())
        // 传感器 30 秒前报过一次，之后再没上报：不能拿它当“此刻的气压”
        barometer.emit(1013.25, BASE_TIME.minusSeconds(30))
        fiveMovingSamples().forEach { location.emit(it) }
        awaitAtLeastOnePoint(repository)

        val point = store.pointsOf(sessionId(repository)).first()
        assertNull(point.pressureHpa)
        assertNull(point.pressureDeltaMeters)
    }

    @Test
    fun pressureDeltaIsMeasuredFromTheFirstReading() = runBlocking {
        val store = FakeTrackStore()
        val barometer = FakeBarometerSource()
        val location = FakeLocationSource()
        val repository = repository(location = location, store = store, barometer = barometer)

        assertEquals(TrackStartResult.Started, repository.start())
        barometer.emit(1013.25, BASE_TIME.plusMillis(500))
        location.emit(sample(30.0, 120.0, BASE_TIME))
        location.emit(sample(30.0001, 120.0, BASE_TIME.plusMillis(2_000)))
        awaitPointCount(repository, 1)

        // 再降 1 hPa：相对基准约上升 8.4 米
        barometer.emit(1012.25, BASE_TIME.plusMillis(3_000))
        location.emit(sample(30.0002, 120.0, BASE_TIME.plusMillis(4_000)))
        awaitPointCount(repository, 2)

        val second = store.pointsOf(sessionId(repository))[1]
        assertEquals(1012.25, second.pressureHpa!!, 1e-6)
        assertEquals(8.4, second.pressureDeltaMeters!!, 0.5)
    }

    @Test
    fun gnssSnapshotIsPublishedWhileRecordingAndClearedOnStop() = runBlocking {
        val gnss = FakeGnssMonitor()
        val repository = repository(gnss = gnss)

        assertEquals(TrackStartResult.Started, repository.start())
        gnss.emit(GnssSnapshot(satellitesInView = 12, satellitesInFix = 9))
        withTimeout(2_000) { repository.gnss.first { it != null } }
        assertEquals(9, repository.gnss.value?.satellitesInFix)

        repository.stop()

        assertNull(repository.gnss.value, "停记之后卫星格要消失，不能留着最后一条读数")
        assertNull(repository.barometer.value)
    }

    @Test
    fun pointInfoReportsCumulativeDistance() = runBlocking {
        val store = FakeTrackStore()
        val id = store.createSession("20261205-100000", BASE_TIME)
        store.points.getValue(id).apply {
            add(point(1, 30.0, BASE_TIME))
            add(point(2, 30.001, BASE_TIME.plusMillis(2_000)))
        }
        val repository = repository(store = store)

        val info = repository.pointInfo(id, 1)!!

        assertEquals(2, info.seq)
        assertEquals(111.2, info.distanceMeters, 0.5, "累计距离与面板总里程同一口径")
        assertNull(repository.pointInfo(id, 9), "索引越界只是没有气泡，不是错误")
    }

    @Test
    fun listFillsGpxBytesOnlyForExistingFiles() = runBlocking {
        val store = FakeTrackStore()
        val withFile = store.createSession("20261205-100000", BASE_TIME)
        val withoutFile = store.createSession("20261205-110000", BASE_TIME.plusSeconds(3_600))
        assertTrue(paths.ensureTracksDir())
        val file = paths.gpxFile("20261205-100000")
        file.writeText("<gpx version=\"1.1\"/>")
        store.attachGpxFile(withFile, file.name, BASE_TIME)
        val repository = repository(store = store)

        val rows = repository.list().associateBy { it.id }

        assertEquals(file.length(), rows.getValue(withFile).gpxBytes)
        assertNull(rows.getValue(withoutFile).gpxBytes, "没有文件的行走显示横线，而不是 0 B")
    }

    // ---- 夹具 ----

    private fun repository(
        location: FakeLocationSource = FakeLocationSource(),
        store: FakeTrackStore = FakeTrackStore(),
        barometer: FakeBarometerSource = FakeBarometerSource(),
        gnss: FakeGnssMonitor = FakeGnssMonitor(),
        settings: FakeSettingsRepository = FakeSettingsRepository(),
    ): TrackRepositoryImpl = TrackRepositoryImpl(
        location = location,
        store = store,
        paths = paths,
        writer = GpxFileWriter(paths, dispatchers),
        dispatchers = dispatchers,
        // 导出才用 Context；本组用例不碰 SAF，给一个无 base 的壳即可
        context = ContextWrapper(null),
        barometerSource = barometer,
        gnssMonitor = gnss,
        settingsRepository = settings,
        // 导入走真实实现，但本组用例不调 importGpx（那需要真实的 contentResolver）
        importer = GpxTrackImporter(
            store = store,
            paths = paths,
            writer = GpxFileWriter(paths, dispatchers),
            context = ContextWrapper(null),
        ),
    )

    private fun recordingState(repository: TrackRepositoryImpl): TrackSessionState.Recording {
        val state = repository.session.value
        assertTrue(state is TrackSessionState.Recording, "应处于 Recording，实际 $state")
        return state as TrackSessionState.Recording
    }

    private fun sessionId(repository: TrackRepositoryImpl): Long =
        recordingState(repository).session.id

    private suspend fun awaitMarker(repository: TrackRepositoryImpl, sample: LocationSample) {
        withTimeout(2_000) { repository.marker.first { it == sample } }
    }

    private suspend fun awaitPointCount(repository: TrackRepositoryImpl, expected: Int) {
        withTimeout(2_000) { repository.stats.first { it?.pointCount == expected } }
    }

    /** 等“至少落库一个点”：批量发采样时点数会一次跳到 5，等精确值会漏。 */
    private suspend fun awaitAtLeastOnePoint(repository: TrackRepositoryImpl) {
        withTimeout(2_000) { repository.stats.first { (it?.pointCount ?: 0) >= 1 } }
    }

    private fun sample(
        latitude: Double,
        longitude: Double,
        timeUtc: Instant,
        accuracyMeters: Float = 5f,
        provider: String = "gps",
    ): LocationSample = LocationSample(
        latitude = latitude,
        longitude = longitude,
        altitudeMeters = 10.0,
        accuracyMeters = accuracyMeters,
        speedMps = null,
        bearingDegrees = null,
        timeUtc = timeUtc,
        provider = provider,
    )

    private fun point(seq: Int, latitude: Double, timeUtc: Instant): TrackPoint = TrackPoint(
        seq = seq,
        latitude = latitude,
        longitude = 120.0,
        altitudeMeters = 10.0,
        accuracyMeters = 5f,
        speedMps = null,
        timeUtc = timeUtc,
    )

    /**
     * 2 秒一步、每步约 11 米：既不被“太近”也不被“隐含速度太离谱”丢掉。
     *
     * 多给一颗：第一颗只作“同来源确认”，正式落库从第二颗开始（见 `TrackPointFilter`）。
     */
    private fun fiveMovingSamples(): List<LocationSample> = (0 until 6).map { index ->
        sample(
            latitude = 30.0 + index * 0.0001,
            longitude = 120.0,
            timeUtc = BASE_TIME.plusMillis(index * 2_000L),
        )
    }

    private class FakeLocationSource(
        private val availability: LocationAvailability = LocationAvailability.Available(listOf("gps")),
    ) : LocationSource {

        private val channel = Channel<LocationSample>(Channel.UNLIMITED)

        override fun samples(): Flow<LocationSample> = channel.receiveAsFlow()

        override fun availability(): LocationAvailability = availability

        suspend fun emit(sample: LocationSample) {
            channel.send(sample)
        }
    }

    /**
     * 内存版 [TrackStore]：会话与点都放 `mutableListOf`/`Map`，只实现接口语义。
     *
     * 软删按“行仍在、`deletedAt` 置位”模拟，`session()` 与列表查询滤掉已删行——与真实实现
     * 的“点行保留、界面不可见”一致；`points()` 保留全部点，方便断言“删除不删点”。
     */
    private class FakeTrackStore : TrackStore {

        val sessions = linkedMapOf<Long, TrackSession>()
        val points = mutableMapOf<Long, MutableList<TrackPoint>>()

        /** 走批量入口的次数：导入必须用它，不能逐点 append。 */
        var appendPointsCalls = 0
        val deletedAt = mutableMapOf<Long, Instant>()

        private var nextId = 1L

        override suspend fun createSession(name: String, startedAtUtc: Instant): Long {
            val id = nextId++
            sessions[id] = TrackSession(
                id = id,
                name = name,
                startedAtUtc = startedAtUtc,
                endedAtUtc = null,
                status = TrackStatus.RECORDING,
                stats = TrackStats.Empty,
                gpxFile = null,
            )
            points[id] = mutableListOf()
            return id
        }

        override suspend fun appendPoint(sessionId: Long, point: TrackPoint) {
            points.getValue(sessionId).add(point)
        }

        override suspend fun appendPoints(sessionId: Long, points: List<TrackPoint>) {
            this@FakeTrackStore.points.getValue(sessionId).addAll(points)
            appendPointsCalls += 1
        }

        override suspend fun updateStats(sessionId: Long, stats: TrackStats) {
            sessions[sessionId] = sessions.getValue(sessionId).copy(stats = stats)
        }

        override suspend fun reopenSession(sessionId: Long) {
            sessions[sessionId] = sessions.getValue(sessionId).copy(
                endedAtUtc = null,
                status = TrackStatus.RECORDING,
            )
        }

        override suspend fun finishSession(sessionId: Long, endedAtUtc: Instant, stats: TrackStats) {
            sessions[sessionId] = sessions.getValue(sessionId).copy(
                endedAtUtc = endedAtUtc,
                status = TrackStatus.COMPLETED,
                stats = stats,
            )
        }

        override suspend fun clearGpxFile(sessionId: Long) {
            sessions[sessionId] = sessions.getValue(sessionId).copy(gpxFile = null)
        }

        override suspend fun attachGpxFile(sessionId: Long, fileName: String, writtenAtUtc: Instant) {
            sessions[sessionId] = sessions.getValue(sessionId).copy(gpxFile = fileName)
        }

        override suspend fun sessions(): List<TrackSession> = sessions.values
            .filter { it.id !in deletedAt }
            .sortedByDescending { it.startedAtUtc }

        /** 不过滤软删：与真实实现的 `SELECT_BY_ID` 一致（内部要能读到已删除的会话）。 */
        override suspend fun session(id: Long): TrackSession? = sessions[id]

        override suspend fun points(sessionId: Long): List<TrackPoint> =
            points[sessionId].orEmpty().toList()

        override suspend fun unfinishedSession(): TrackSession? = sessions.values
            .filter { it.status == TrackStatus.RECORDING && it.id !in deletedAt }
            .maxByOrNull { it.startedAtUtc }

        override suspend fun softDelete(sessionId: Long, deletedAtUtc: Instant) {
            deletedAt[sessionId] = deletedAtUtc
        }

        override suspend fun pointCount(sessionId: Long): Long =
            points[sessionId]?.size?.toLong() ?: 0L

        override suspend fun sessionNames(): Set<String> = sessions.values.map { it.name }.toSet()

        override fun consumeDatabaseReset(): Boolean = false

        fun pointsOf(sessionId: Long): List<TrackPoint> = points[sessionId].orEmpty().toList()
    }

    /**
     * 气压源替身：默认没有传感器（平板、模拟器），需要时手动推读数。
     *
     * 用 `MutableSharedFlow` 而不是 Channel：读数可能被多次发（每次都算“最新一条”），
     * 而 Channel 一条只能被消费一次，重复发第二颗会卡在缓冲里。
     */
    private class FakeBarometerSource(
        private val available: Boolean = true,
    ) : BarometerSource {

        private val flow = MutableSharedFlow<BarometerReading>(extraBufferCapacity = 64)

        override fun readings(): Flow<BarometerReading> = flow

        override fun isAvailable(): Boolean = available

        fun emit(pressureHpa: Double, timeUtc: Instant) {
            flow.tryEmit(BarometerReading(pressureHpa = pressureHpa, timeUtc = timeUtc))
        }
    }

    /** GNSS 替身：需要时推快照。 */
    private class FakeGnssMonitor(
        private val available: Boolean = true,
    ) : GnssMonitor {

        private val flow = MutableSharedFlow<GnssSnapshot?>(extraBufferCapacity = 16)

        override fun snapshots(): Flow<GnssSnapshot?> = flow

        override fun isAvailable(): Boolean = available

        fun emit(snapshot: GnssSnapshot) {
            flow.tryEmit(snapshot)
        }
    }

    /** 设置替身：只用到“只用高精度来源”这一个开关。 */
    private class FakeSettingsRepository(
        initial: MapSettings = MapSettings.DEFAULT,
    ) : SettingsRepository {

        override val settings = MutableStateFlow(initial)

        override suspend fun load() = Unit

        override suspend fun update(transform: (MapSettings) -> MapSettings) {
            settings.value = transform(settings.value)
        }
    }

    private companion object {
        val BASE_TIME: Instant = Instant.parse("2026-12-05T06:30:12.123Z")
    }
}




