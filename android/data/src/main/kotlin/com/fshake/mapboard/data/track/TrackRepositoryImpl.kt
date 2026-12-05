package com.fshake.mapboard.data.track

import android.content.Context
import androidx.core.net.toUri
import com.fshake.mapboard.data.location.LocationUnavailableException
import com.fshake.mapboard.data.location.SimulatedTrackInjector
import com.fshake.mapboard.domain.AppDispatchers
import com.fshake.mapboard.domain.error.TrackError
import com.fshake.mapboard.domain.error.TrackNotice
import com.fshake.mapboard.domain.model.LocationSample
import com.fshake.mapboard.domain.model.TrackGeometry
import com.fshake.mapboard.domain.model.TrackPoint
import com.fshake.mapboard.domain.model.TrackSession
import com.fshake.mapboard.domain.model.TrackSessionState
import com.fshake.mapboard.domain.model.TrackStats
import com.fshake.mapboard.domain.model.TrackStatus
import com.fshake.mapboard.domain.repo.ExportTarget
import com.fshake.mapboard.domain.repo.LocationAvailability
import com.fshake.mapboard.domain.repo.LocationSource
import com.fshake.mapboard.domain.repo.TrackDeleteResult
import com.fshake.mapboard.domain.repo.TrackExportResult
import com.fshake.mapboard.domain.repo.TrackFinishResult
import com.fshake.mapboard.domain.repo.TrackLoadResult
import com.fshake.mapboard.domain.repo.TrackRepository
import com.fshake.mapboard.domain.repo.TrackStartResult
import com.fshake.mapboard.domain.repo.TrackStopResult
import com.fshake.mapboard.domain.repo.TrackStore
import com.fshake.mapboard.domain.track.TrackPointFilter
import com.fshake.mapboard.domain.track.TrackStatsAccumulator
import com.fshake.mapboard.domain.track.RejectReason
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * 轨迹记录编排：把定位采样、采点策略、统计与库/文件串成一个会话。
 *
 * 三个关键取舍：
 * 1. **自己持作用域**：Activity 销毁、界面重建都不能中断记录，所以收集协程挂在仓储自己的
 *    `SupervisorJob` 上，而不是调用方的生命周期里。进程被系统杀掉时靠库里已提交的行 +
 *    “未结束会话”续记兜住，这里不追求进程级持久。
 * 2. **状态流是唯一真相**：界面不记“我点过开始”，只看 [session]；服务被别处停掉时状态会
 *    如实回到 Idle。
 * 3. **停止时从库里重算**：记录中每次加点都会增量更新统计，但停止时按库里的点重放一遍，
 *    保证面板最终数字、GPX 里的 `<extensions>` 与会话行三者一致，不信任内存累计值。
 *
 * 状态转换（[start]/[stop]/[resume]/[finishLeftover]/[delete]）用一把互斥锁串行化：
 * 通知栏停止、界面停止、服务被销毁可能同时到达，重复收尾会写出两份文件。
 */
@Singleton
class TrackRepositoryImpl @Inject constructor(
    private val location: LocationSource,
    private val store: TrackStore,
    private val paths: TrackPaths,
    private val writer: GpxFileWriter,
    private val dispatchers: AppDispatchers,
    @ApplicationContext private val context: Context,
) : TrackRepository {

    private val mutableSession = MutableStateFlow<TrackSessionState>(TrackSessionState.Idle)
    override val session: StateFlow<TrackSessionState> = mutableSession.asStateFlow()

    private val mutableStats = MutableStateFlow<TrackStats?>(null)
    override val stats: StateFlow<TrackStats?> = mutableStats.asStateFlow()

    /**
     * 最近一次原始采样。
     *
     * 每个 raw sample 都写，不管 [TrackPointFilter] 收不收——蓝点要跟手，过滤是“落不落库”
     * 的策略，不是“看不看得见”的策略。
     */
    private val mutableMarker = MutableStateFlow<LocationSample?>(null)
    override val marker: StateFlow<LocationSample?> = mutableMarker.asStateFlow()

    /**
     * 最近一个真的落库的点。
     *
     * 叠加层读它而不是 [marker]：原始采样含被采点策略丢掉的那些（静止漂移、精度太差、
     * 另一个来源在几公里外的假点），拿它们画线会在图上多出一条根本不存在的长线。
     */
    private val mutableAcceptedPoint = MutableStateFlow<TrackPoint?>(null)
    override val acceptedPoint: StateFlow<TrackPoint?> = mutableAcceptedPoint.asStateFlow()

    private val mutableNotice = MutableStateFlow<TrackNotice?>(null)
    override val notice: StateFlow<TrackNotice?> = mutableNotice.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + dispatchers.io)

    /** 串行化会话状态转换；收集协程本身不拿这把锁，避免停止时自己等自己。 */
    private val operationMutex = Mutex()

    private var collectJob: Job? = null

    override suspend fun start(): TrackStartResult = operationMutex.withLock {
        if (session.value is TrackSessionState.Recording) {
            // 重复点开始是幂等的：不能再建一条空会话
            return@withLock TrackStartResult.AlreadyRecording
        }
        when (location.availability()) {
            LocationAvailability.AllDisabled ->
                return@withLock TrackStartResult.Failed(TrackError.LocationServicesOff)
            LocationAvailability.NoProvider ->
                return@withLock TrackStartResult.Failed(TrackError.NoLocationProvider)
            // Unknown 是“查不出来”（测试替身、极端机型）：放行，让系统真的送点或报错
            is LocationAvailability.Available, LocationAvailability.Unknown -> Unit
        }

        val startedAtUtc = Instant.now()
        try {
            // 保底：库里已经有一条未结束的会话时不能再建第二条（§6.6）。界面在“刚启动、
            // 列表还没读完”或“读列表失败过一次”时并不知道有遗留会话，只能靠这里挡。
            val leftover = store.unfinishedSession()
            if (leftover != null) {
                return@withLock TrackStartResult.Failed(TrackError.LeftoverExists(leftover.name))
            }
            val desired = paths.newName(startedAtUtc, ZoneId.systemDefault())
            // 同一秒内两次开始会撞名；会话名就是 GPX 基名，重名会互相覆盖文件
            val name = paths.uniqueName(desired, store.sessionNames())
            val id = store.createSession(name, startedAtUtc)
            val record = TrackSession(
                id = id,
                name = name,
                startedAtUtc = startedAtUtc,
                endedAtUtc = null,
                status = TrackStatus.RECORDING,
                stats = TrackStats.Empty,
                gpxFile = null,
            )
            mutableStats.value = TrackStats.Empty
            mutableSession.value = TrackSessionState.Recording(record, resumed = false)
            launchCollector(
                record = record,
                accumulator = TrackStatsAccumulator(startedAtUtc),
                firstSeq = 1,
            )
            // 库可能刚被重建过（损坏自动恢复）：一开记录就能在面板里看见“历史没了”，
            // 提示要在用户开始找旧轨迹之前到
            notifyIfReset()
            TrackStartResult.Started
        } catch (e: Exception) {
            // 建会话就失败：不留 Recording 状态，也不留半截会话
            mutableSession.value = TrackSessionState.Idle
            TrackStartResult.Failed(databaseError(e))
        }
    }

    override suspend fun stop(): TrackStopResult = operationMutex.withLock {
        val recording = session.value as? TrackSessionState.Recording
            ?: return@withLock TrackStopResult.Nothing
        stopLocked(recording)
    }

    override suspend fun resume(): TrackStartResult = operationMutex.withLock {
        if (session.value is TrackSessionState.Recording) {
            return@withLock TrackStartResult.AlreadyRecording
        }
        // 与 start() 同口径：崩溃恢复是本功能的主场景，用户很可能在崩溃期间关掉了定位。
        // 不查这一下会进入 Recording、收集协程立刻因定位不可用而结束，界面却显示
        // “记录中 / 等待定位…”，一颗点也不会再来，也没有 E2/E3 的提示。
        when (location.availability()) {
            LocationAvailability.AllDisabled ->
                return@withLock TrackStartResult.Failed(TrackError.LocationServicesOff)
            LocationAvailability.NoProvider ->
                return@withLock TrackStartResult.Failed(TrackError.NoLocationProvider)
            is LocationAvailability.Available, LocationAvailability.Unknown -> Unit
        }
        val leftover = try {
            store.unfinishedSession()
        } catch (e: Exception) {
            return@withLock TrackStartResult.Failed(databaseError(e))
        } ?: return@withLock TrackStartResult.Failed(TrackError.LeftoverMissing)

        val points = try {
            store.points(leftover.id)
        } catch (e: Exception) {
            return@withLock TrackStartResult.Failed(databaseError(e))
        }
        // 从库里的点重放一遍：进程被杀前内存里的统计已经没了，只有库里的点可信
        val accumulator = TrackStatsAccumulator(leftover.startedAtUtc)
        var replayed = TrackStats.Empty
        points.forEach { point -> replayed = accumulator.add(point) }
        val resumedSession = leftover.copy(status = TrackStatus.RECORDING, stats = replayed)
        mutableStats.value = replayed
        mutableSession.value = TrackSessionState.Recording(resumedSession, resumed = true)
        launchCollector(
            record = resumedSession,
            accumulator = accumulator,
            // seq 接着库里最大的往后排：复用 seq 会撞主键，也会打乱导出顺序
            firstSeq = (points.maxOfOrNull { it.seq } ?: 0) + 1,
            // 续记的第一颗落库点必须是分段起点：崩溃到续记之间设备可能已经移动很远，
            // 不标记的话这段位移会被算进里程，地图上也会从旧位置拉一条直线过来
            firstPointStartsSegment = true,
        )
        TrackStartResult.Started
    }

    override suspend fun finishLeftover(): TrackFinishResult = operationMutex.withLock {
        val recording = session.value as? TrackSessionState.Recording
        if (recording != null) {
            // 已经在记这条会话：走与 stop() 完全相同的收尾路径，避免两套定稿逻辑
            return@withLock stopLocked(recording).toFinishResult()
        }
        val leftover = try {
            store.unfinishedSession()
        } catch (e: Exception) {
            return@withLock TrackFinishResult.Failed(databaseError(e))
        } ?: return@withLock TrackFinishResult.Failed(TrackError.LeftoverMissing)
        finalizeSession(leftover).toFinishResult()
    }

    override suspend fun list(): List<TrackSession> = store.sessions().also { notifyIfReset() }

    override suspend fun load(id: Long): TrackLoadResult {
        val record = try {
            store.session(id)
        } catch (e: Exception) {
            return TrackLoadResult.Failed(databaseError(e))
        } ?: return TrackLoadResult.Failed(TrackError.LoadFailed("这条轨迹已经不存在了"))
        val points = try {
            store.points(id)
        } catch (e: Exception) {
            return TrackLoadResult.Failed(databaseError(e))
        }
        // 会话行里没有平均速度/当前速度这两列（它们是“由点算出来的”），这里按与 stop() 完全
        // 相同的累加器重放一遍。少了这一步，重新打开一条历史轨迹时“平均速度”永远显示为空。
        val accumulator = TrackStatsAccumulator(record.startedAtUtc)
        var stats = record.stats
        points.forEach { point -> stats = accumulator.add(point) }
        return TrackLoadResult.Loaded(TrackGeometry(points = points, stats = stats))
    }

    override suspend fun delete(id: Long): TrackDeleteResult = operationMutex.withLock {
        val recording = session.value as? TrackSessionState.Recording
        if (recording != null && recording.session.id == id) {
            // 记录中的会话还在写点，软删会让“正在记录的会话被隐藏”这种矛盾状态出现
            return@withLock TrackDeleteResult.Failed(TrackError.DatabaseFailed("正在记录，不能删除"))
        }
        val record = try {
            store.session(id)
        } catch (e: Exception) {
            return@withLock TrackDeleteResult.Failed(databaseError(e))
        } ?: return@withLock TrackDeleteResult.Failed(TrackError.LeftoverMissing)

        try {
            store.softDelete(id, Instant.now())
        } catch (e: Exception) {
            return@withLock TrackDeleteResult.Failed(databaseError(e))
        }
        // 点行按设计保留（软删），但私有 GPX 是纯派生数据，删掉省空间；不存在不算失败
        val gpx = paths.gpxFile(record.name)
        if (gpx.isFile && !gpx.delete()) {
            Timber.w("GPX 文件删除失败，稍后可手动清理：%s", gpx.name)
        }
        TrackDeleteResult.Deleted
    }

    override suspend fun export(id: Long, target: ExportTarget): TrackExportResult =
        withContext(dispatchers.io) {
            val record = try {
                store.session(id)
            } catch (e: Exception) {
                return@withContext TrackExportResult.Failed(
                    TrackError.ExportFailed(e.message ?: e.javaClass.simpleName),
                )
            } ?: return@withContext TrackExportResult.Failed(TrackError.ExportFailed("这条轨迹已经不存在了"))

            try {
                val output = context.contentResolver.openOutputStream(target.uri.toUri())
                    ?: return@withContext TrackExportResult.Failed(
                        TrackError.ExportFailed("无法打开导出目标"),
                    )
                output.use { sink ->
                    // 有定稿文件就直接复制；没有（记录中、或停止时没生成成功）就现算一份
                    // **写进这条流**。绝不能把现算的那份落到 tracks/ 的定稿文件名上：
                    // 记录中导出会把半截数据写成会话的私有文件，之后它又被当成定稿复制出去。
                    val source = privateGpx(record)
                    if (source != null) {
                        source.inputStream().use { input -> input.copyTo(sink) }
                    } else {
                        val points = store.points(id)
                        if (points.size < MIN_POINTS_FOR_GPX) {
                            // 与停止时同口径：一个点连不成轨迹，导出的只会是空文件
                            return@withContext TrackExportResult.Failed(TrackError.NothingRecorded)
                        }
                        writer.writeTo(sink, record, points, statsOf(record, points))
                    }
                }
                TrackExportResult.Exported
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                TrackExportResult.Failed(TrackError.ExportFailed(e.message ?: e.javaClass.simpleName))
            }
        }

    override suspend fun findUnfinished(): TrackSession? = store.unfinishedSession()

    /**
     * 只重生成私有 GPX，不改会话状态。
     *
     * 面板的“重试生成”走这里：会话已 `COMPLETED`、点也在库里，只是文件那一步失败了。
     * 不改 `status`/`ended_at_utc`（会话早已结束），只重算统计写文件并回填文件名；
     * 若目标其实还在记录（崩溃留下的未结束会话），先按停止路径收尾，避免两份逻辑。
     */
    override suspend fun retryGpx(id: Long): TrackFinishResult = operationMutex.withLock {
        val record = try {
            store.session(id)
        } catch (e: Exception) {
            return@withLock TrackFinishResult.Failed(databaseError(e))
        } ?: return@withLock TrackFinishResult.Failed(TrackError.LeftoverMissing)

        val recording = session.value as? TrackSessionState.Recording
        if (recording != null && recording.session.id == id) {
            // 正在记录的会话：先按 stop() 的幂等路径收尾（重算 + 定稿 + 写文件）
            return@withLock stopLocked(recording).toFinishResult()
        }
        if (record.status == TrackStatus.RECORDING) {
            // 库里仍是 recording 但当前没有收集协程（进程被杀/服务已停）：等价于 finishLeftover
            return@withLock finalizeSession(record).toFinishResult()
        }

        val points = try {
            store.points(id)
        } catch (e: Exception) {
            return@withLock TrackFinishResult.Failed(databaseError(e))
        }
        // 用与 stop() 同一口径重放统计，写进文件头部；不直接采信库里的旧统计
        val stats = statsOf(record, points)
        if (points.size < MIN_POINTS_FOR_GPX) {
            // 与 stop() 同口径：一颗点连不成轨迹，不生成空文件
            return@withLock TrackFinishResult.Finished(record, gpxWritten = false)
        }
        val file = try {
            writer.write(record, points, stats)
        } catch (e: CancellationException) {
            // 同 finalizeSession：取消不能被翻译成“写文件失败 + GpxPending”
            throw e
        } catch (e: Exception) {
            Timber.w(e, "重试生成 GPX 失败，会话 %d", id)
            null
        }
        if (file == null) {
            postNotice(TrackNotice.GpxPending)
            return@withLock TrackFinishResult.Finished(record, gpxWritten = false)
        }
        try {
            store.attachGpxFile(id, file.name, Instant.now())
        } catch (e: Exception) {
            return@withLock TrackFinishResult.Failed(databaseError(e))
        }
        TrackFinishResult.Finished(record.copy(gpxFile = file.name), gpxWritten = true)
    }

    override fun dismissNotice() {
        mutableNotice.value = null
    }

    override fun postNotice(notice: TrackNotice) {
        // 前台服务只能拿到接口：超时退出等提示由它投递，读取统一走 notice
        mutableNotice.value = notice
    }

    override suspend fun onServiceStopped() {
        // 只在真的还在记录时收尾；与 stop() 共用 operationMutex，且 stop() 在锁里会再次判断
        // 状态——上层“先 stop() 再 launcher.stop() → onDestroy()”的第二条路径会看到 Idle，
        // 直接跳过，不会重算统计或写出第二份 GPX。
        if (session.value !is TrackSessionState.Recording) {
            return
        }
        stop()
    }

    /**
     * 收尾：取消收集 → 从库里重算统计 → 定稿 → 写 GPX → 回 Idle。
     *
     * 先把状态切到 [TrackSessionState.Stopping] 再取消收集，界面能立刻禁用停止按钮；
     * 无论成功失败最后都回 Idle，不把“正在停止”卡死。
     */
    private suspend fun stopLocked(recording: TrackSessionState.Recording): TrackStopResult {
        mutableSession.value = TrackSessionState.Stopping
        collectJob?.cancelAndJoin()
        collectJob = null
        return try {
            finalizeSession(recording.session)
        } finally {
            mutableSession.value = TrackSessionState.Idle
        }
    }

    /**
     * 定稿一条会话（不再收集）。
     *
     * GPX 写失败不算整体失败：会话已经 completed，数据在库里，只是文件没生成；
     * 面板据此给出“重试生成”，所以这里返回 `gpxWritten=false` 并设 [TrackNotice.GpxPending]。
     */
    private suspend fun finalizeSession(record: TrackSession): TrackStopResult {
        val points = try {
            store.points(record.id)
        } catch (e: Exception) {
            return TrackStopResult.Failed(databaseError(e))
        }

        // 用与记录中相同的累加器重放：停机时的数字必须与库里的点一致
        val finalStats = statsOf(record, points)
        val endedAtUtc = Instant.now()
        try {
            store.finishSession(record.id, endedAtUtc, finalStats)
        } catch (e: Exception) {
            return TrackStopResult.Failed(databaseError(e))
        }
        // 保留最终统计：面板停止后仍要显示最终数字，不能一收尾就把 stats 清空
        mutableStats.value = finalStats

        var finished = record.copy(
            endedAtUtc = endedAtUtc,
            status = TrackStatus.COMPLETED,
            stats = finalStats,
        )
        // 一个点连不成一条轨迹：写出来的是一份 0 条 <trkpt> 的空 GPX，列表却会把它当正常
        // 轨迹、导出还能导出。按 E4 处理：会话 completed、不生成文件，由界面提示。
        if (points.size < MIN_POINTS_FOR_GPX) {
            return TrackStopResult.Stopped(finished, gpxWritten = false)
        }
        val file = try {
            writer.write(finished, points, finalStats)
        } catch (e: CancellationException) {
            // 取消不是“写文件失败”：透传出去，别把它翻译成 GpxPending + gpxWritten=false。
            // 会话此时已经定稿（finishSession 在上一步就提交了），库里的点是完整的，
            // 下次打开列表会显示“未生成文件”，用户可以重试。
            throw e
        } catch (e: Exception) {
            Timber.w(e, "GPX 生成失败，会话 %d 已定稿", record.id)
            null
        }
        if (file == null) {
            mutableNotice.value = TrackNotice.GpxPending
            return TrackStopResult.Stopped(finished, gpxWritten = false)
        }
        finished = finished.copy(gpxFile = file.name)
        try {
            store.attachGpxFile(record.id, file.name, Instant.now())
        } catch (e: Exception) {
            return TrackStopResult.Failed(databaseError(e))
        }
        return TrackStopResult.Stopped(finished, gpxWritten = true)
    }

    /**
     * 起收集协程：采点 → 落库 → 增量统计 → 定稿前每 [STATS_FLUSH_MS] 回写一次会话行。
     *
     * 回写不是为了让界面好看（界面读状态流），而是为了进程被杀后“未结束会话”列表能显示
     * 大致进度；因此不需要定时器，用采样到达时的 `Instant.now()` 差值判断即可。
     */
    private fun launchCollector(
        record: TrackSession,
        accumulator: TrackStatsAccumulator,
        firstSeq: Int,
        firstPointStartsSegment: Boolean = false,
    ) {
        collectJob?.cancel()
        // 调试注入器开的自定义 provider 必须排在 gps/fused 之前，否则它会被“一直报同一个
        // 错误坐标但每秒都在回调”的真实 provider 饿死（模拟器实测：100 秒 0 个点）。
        // 真实设备上不存在这个 provider，这条偏好等于没写。
        val filter = TrackPointFilter(preferredProviders = listOf(SimulatedTrackInjector.PROVIDER))
        var nextSeq = firstSeq
        var lastStatsFlushAt = Instant.now()
        var firstAcceptedSeen = false
        var lastDropLogAt = Instant.now()
        // 丢弃原因计数：按节拍汇总打一条，既不刷屏又能支撑现场排查
        val dropped = mutableMapOf<RejectReason, Int>()
        collectJob = scope.launch {
            try {
                location.samples().collect { raw ->
                    // 蓝点不受过滤影响：即使这个点太近/精度差不落库，也要让用户看到当前位置
                    mutableMarker.value = raw
                    val decision = filter.offer(raw)
                    if (!decision.accepted) {
                        decision.rejectedBecause?.let { reason ->
                            dropped[reason] = (dropped[reason] ?: 0) + 1
                            // 长时间原地不动时会一直有点被丢、却没有任何点被接受，所以这个
                            // 节拍不能搭在“回写统计”那一段上，否则排查“这段为什么没有点”
                            // 只能看到一个静止的日志文件。
                            val now = Instant.now()
                            if (now.toEpochMilli() - lastDropLogAt.toEpochMilli() >= DROP_LOG_INTERVAL_MS) {
                                Timber.i("采点丢弃（近 %d 秒）：%s，会话 %d", DROP_LOG_INTERVAL_MS / 1000, dropped, record.id)
                                dropped.clear()
                                lastDropLogAt = now
                            }
                        }
                        return@collect
                    }
                    // 换了来源（或这是续记后的第一颗）：标成新分段，统计（实时与停止后重算）
                    // 都会跳过这一次距离
                    val startsSegment = decision.providerChanged || (firstPointStartsSegment && !firstAcceptedSeen)
                    firstAcceptedSeen = true
                    val point = raw.toTrackPoint(nextSeq, startsSegment)
                    store.appendPoint(record.id, point)
                    // 落库成功了才对外发布：叠加层据此画线，画出来的必须就是库里的那些点
                    mutableAcceptedPoint.value = point
                    nextSeq += 1
                    val updated = accumulator.add(point)
                    mutableStats.value = updated
                    // 用 update 做“只在仍是这条 Recording 时改统计”：stop() 可能已经把状态
                    // 切到 Stopping，直接赋值会把“正在停止”覆盖回 Recording
                    mutableSession.update { current ->
                        if (current is TrackSessionState.Recording && current.session.id == record.id) {
                            current.copy(session = current.session.copy(stats = updated))
                        } else {
                            current
                        }
                    }
                    val now = Instant.now()
                    if (now.toEpochMilli() - lastStatsFlushAt.toEpochMilli() >= STATS_FLUSH_MS) {
                        store.updateStats(record.id, updated)
                        lastStatsFlushAt = now
                    }
                }
                // 流自然结束（provider 全被关掉、采样源实现结束流）：会话继续等人打开定位
                Timber.w("定位采样流结束，会话 %d 继续等待定位", record.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: LocationUnavailableException) {
                // 定位暂时没了就把用户的会话杀掉是最糟的选择：保持 Recording，等下次开始时
                // 系统会通过 availability 重新判断，用户也能手动停止拿到已有数据
                Timber.w(e, "定位不可用（%s），会话 %d 保持记录", e.reason, record.id)
            } catch (e: Exception) {
                // 落库失败（磁盘满、库损坏）：继续记下去只会每个点都失败，停止并让会话留在库里，
                // 重开后可以走“未结束会话”的结束/续记路径，不丢已写的点。
                // 但一定要让用户知道：静默停记录等于“以为还在记，其实什么都没写”（E11）。
                Timber.e(e, "轨迹记录协程异常，会话 %d 停止记录", record.id)
                mutableNotice.value = TrackNotice.DatabaseFailed(e.message.orEmpty())
                mutableSession.update { current ->
                    if (current is TrackSessionState.Recording) TrackSessionState.Idle else current
                }
            }
        }
    }

    /**
     * 私有 GPX 的现有文件。
     *
     * `gpx_file` 列存的是**完整文件名**（如 `20261205-143012.gpx`），所以直接拼 tracks 目录；
     * 不能再经 [TrackPaths.gpxFile]——它只接基名，会把值拼成 `.gpx.gpx`。兼容只有基名的旧值：
     * 退回按 [TrackSession.name] 找。
     */
    private fun privateGpx(record: TrackSession): File? {
        val stored = record.gpxFile?.let { File(paths.tracksDir, it) }
        if (stored != null && stored.isFile) {
            return stored
        }
        val byName = paths.gpxFile(record.name)
        return if (byName.isFile) byName else null
    }

    /**
     * 按库里的点重算一条会话的统计。
     *
     * 记录中的会话行最多 30 秒才回写一次统计，所以任何“要对外给出最终数字”的路径
     * （导出、停止、重试生成文件）都必须按此刻的点重算，不能采信会话行里的旧值。
     */
    private fun statsOf(record: TrackSession, points: List<TrackPoint>): TrackStats {
        val accumulator = TrackStatsAccumulator(record.startedAtUtc)
        var stats = TrackStats.Empty
        points.forEach { point -> stats = accumulator.add(point) }
        return stats
    }

    private fun databaseError(e: Exception): TrackError {
        // 取消不是数据库失败：调用方（界面/服务）离开时不该看到一个伪造的错误
        if (e is CancellationException) throw e
        Timber.e(e, "轨迹数据库操作失败")
        return TrackError.DatabaseFailed(e.message ?: e.javaClass.simpleName)
    }

    /**
     * 库文件损坏被删库重建时，提示用户一次。
     *
     * 放在读列表与开新记录这两个入口：它们之后界面上立刻能看到“历史轨迹没了”，
     * 与其让用户自己发现，不如主动说清“库重建了、GPX 文件还在”。
     */
    private fun notifyIfReset() {
        if (store.consumeDatabaseReset()) {
            mutableNotice.value = TrackNotice.DatabaseReset
        }
    }

    private fun TrackStopResult.toFinishResult(): TrackFinishResult = when (this) {
        is TrackStopResult.Stopped -> TrackFinishResult.Finished(session, gpxWritten)
        is TrackStopResult.Failed -> TrackFinishResult.Failed(error)
        TrackStopResult.Nothing -> TrackFinishResult.Failed(TrackError.LeftoverMissing)
    }

    private fun LocationSample.toTrackPoint(seq: Int, startsSegment: Boolean): TrackPoint = TrackPoint(
        seq = seq,
        latitude = latitude,
        longitude = longitude,
        altitudeMeters = altitudeMeters,
        accuracyMeters = accuracyMeters,
        speedMps = speedMps,
        timeUtc = timeUtc,
        startsSegment = startsSegment,
    )

    private companion object {
        /** 会话行统计回写间隔：进程被杀时最多丢 30 秒的“进度”，点行本身逐条落库不丢。 */
        const val STATS_FLUSH_MS = 30_000L

        /** 少于两颗点就没有“轨迹”可言，不生成 GPX（E4）。 */
        const val MIN_POINTS_FOR_GPX = 2

        /** 采点丢弃原因的汇总节拍。 */
        const val DROP_LOG_INTERVAL_MS = 30_000L
    }
}
