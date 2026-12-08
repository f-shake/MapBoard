package com.fshake.mapboard.data.track

import android.content.Context
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.fshake.mapboard.data.location.LocationUnavailableException
import com.fshake.mapboard.data.location.TrackDebugProvider
import com.fshake.mapboard.domain.AppDispatchers
import com.fshake.mapboard.domain.error.TrackError
import com.fshake.mapboard.domain.error.TrackNotice
import com.fshake.mapboard.domain.model.BarometerReading
import com.fshake.mapboard.domain.model.BarometerState
import com.fshake.mapboard.domain.model.GnssSnapshot
import com.fshake.mapboard.domain.model.LocationSample
import com.fshake.mapboard.domain.model.TrackGeometry
import com.fshake.mapboard.domain.model.TrackPoint
import com.fshake.mapboard.domain.model.TrackPointInfo
import com.fshake.mapboard.domain.model.TrackSession
import com.fshake.mapboard.domain.model.TrackSessionState
import com.fshake.mapboard.domain.model.TrackStats
import com.fshake.mapboard.domain.model.TrackStatus
import com.fshake.mapboard.domain.repo.BarometerSource
import com.fshake.mapboard.domain.repo.ExportTarget
import com.fshake.mapboard.domain.repo.GnssMonitor
import com.fshake.mapboard.domain.repo.LocationAvailability
import com.fshake.mapboard.domain.repo.LocationSource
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
import com.fshake.mapboard.domain.repo.TrackStore
import com.fshake.mapboard.domain.track.PressureAltitude
import com.fshake.mapboard.domain.track.SourcePolicy
import com.fshake.mapboard.domain.track.TrackMath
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
    private val barometerSource: BarometerSource,
    private val gnssMonitor: GnssMonitor,
    private val settingsRepository: SettingsRepository,
    private val importer: GpxTrackImporter,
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

    /** 记录中的卫星状态；停记清空（见 [stopLocked]）。 */
    private val mutableGnss = MutableStateFlow<GnssSnapshot?>(null)
    override val gnss: StateFlow<GnssSnapshot?> = mutableGnss.asStateFlow()

    /** 记录中最近一次气压与相对首点高差；null = 无传感器、无读数或不在记录。 */
    private val mutableBarometer = MutableStateFlow<BarometerState?>(null)
    override val barometer: StateFlow<BarometerState?> = mutableBarometer.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + dispatchers.io)

    /** 串行化会话状态转换；收集协程本身不拿这把锁，避免停止时自己等自己。 */
    private val operationMutex = Mutex()

    private var collectJob: Job? = null

    /** GNSS 与气压两条传感器收集协程；随记录起、随停记取消。 */
    private var sensorJob: Job? = null

    /**
     * 最近一条气压读数。
     *
     * 传感器回调在另一个协程里写、采点协程里读，所以用 `@Volatile` 而不是加锁：
     * 这里只需要“读到一条不太旧的读数”，读到上一次的值也不会算错高差。
     */
    @Volatile
    private var latestBarometer: BarometerReading? = null

    /**
     * 本次会话的气压基准（第一个带气压读数的落库点的绝对气压）。
     *
     * 续记时以库里该会话第一个有气压的点为基准重放，保证“实时算的高差”与“停止后按库重算”
     * 一致——否则续记前后的相对高度会各算各的。
     */
    @Volatile
    private var pressureBaseHpa: Double? = null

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
            // 会话起止各留一行：排查“这段为什么没有点”时，第一步就是对齐
            // “什么时候开始记的”与日志里第一条采样/第一条丢弃之间的时间差
            Timber.i("开始记录：会话 %d（%s）", id, name)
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

    override suspend fun resume(): TrackStartResult = operationMutex.withLock { resumeLocked(null) }

    override suspend fun resume(id: Long): TrackStartResult = operationMutex.withLock { resumeLocked(id) }

    /**
     * 续记的统一实现。
     *
     * [id] 为 null = 接着崩溃留下的未结束会话；否则是用户挑的一条历史轨迹，先把它改回
     * “记录中”（清掉结束时间），后面的重放与分段逻辑与崩溃恢复完全一致。
     */
    private suspend fun resumeLocked(id: Long?): TrackStartResult {
        if (session.value is TrackSessionState.Recording) {
            return TrackStartResult.AlreadyRecording
        }
        // 与 start() 同口径：崩溃恢复是本功能的主场景，用户很可能在崩溃期间关掉了定位。
        // 不查这一下会进入 Recording、收集协程立刻因定位不可用而结束，界面却显示
        // “记录中 / 等待定位…”，一颗点也不会再来，也没有 E2/E3 的提示。
        when (location.availability()) {
            LocationAvailability.AllDisabled ->
                return TrackStartResult.Failed(TrackError.LocationServicesOff)
            LocationAvailability.NoProvider ->
                return TrackStartResult.Failed(TrackError.NoLocationProvider)
            is LocationAvailability.Available, LocationAvailability.Unknown -> Unit
        }
        val leftover = try {
            if (id == null) {
                store.unfinishedSession()
            } else {
                store.session(id) ?: return TrackStartResult.Failed(TrackError.LeftoverMissing)
            }
        } catch (e: Exception) {
            return TrackStartResult.Failed(databaseError(e))
        } ?: return TrackStartResult.Failed(TrackError.LeftoverMissing)
        // 已定稿的轨迹要先回库改成“记录中”：否则停止时会再走一次 finishSession，
        // 期间列表里这条既是“已完成”又是“在写”
        if (id != null) {
            try {
                store.reopenSession(id)
            } catch (e: Exception) {
                return TrackStartResult.Failed(databaseError(e))
            }
        }

        val points = try {
            store.points(leftover.id)
        } catch (e: Exception) {
            return TrackStartResult.Failed(databaseError(e))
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
            // 气压基准跟着库里的第一个气压点重放：续记前后算出的相对高差必须同一基准，
            // 否则停一次再续记，曲线会在接缝处跳一下
            basePressureHpa = points.firstNotNullOfOrNull { it.pressureHpa },
        )
        return TrackStartResult.Started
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

    override suspend fun list(): List<TrackSession> {
        val sessions = store.sessions()
        // 存量清理（A7.3 第 1 条）：旧版本在“一点没记到”时会留下一条 COMPLETED、0 点的空会话，
        // 列表里显示 `0 点 · 0 m`，用户 2026-12-06 要求这类条目不要再出现。这里顺手软删——
        // 只清 COMPLETED 且点数 < 2 的：RECORDING 是崩溃留下的未完成会话，要留给用户续记。
        val empty = sessions.filter {
            it.status == TrackStatus.COMPLETED && it.stats.pointCount < MIN_POINTS_FOR_GPX
        }
        if (empty.isNotEmpty()) {
            empty.forEach { record ->
                runCatching { paths.gpxFile(record.name).delete() }
                runCatching { store.clearGpxFile(record.id) }
                runCatching { store.softDelete(record.id, Instant.now()) }
                    .onFailure { Timber.w(it, "清理空会话失败：%d", record.id) }
            }
            Timber.i("清理了 %d 条 0 点空会话", empty.size)
        }
        val visible = if (empty.isEmpty()) sessions else sessions - empty.toSet()
        val listed = visible.map { record ->
            // 文件大小现读一次：库里没有这一列（它是派生事实，存了会与磁盘漂移），
            // 列表行要显示“3939 B / 1.2 MiB”，没有文件就是 null → 界面显示横线
            record.copy(gpxBytes = privateGpx(record)?.length())
        }
        notifyIfReset()
        return listed
    }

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

    override suspend fun share(id: Long): TrackShareResult = withContext(dispatchers.io) {
        val record = try {
            store.session(id)
        } catch (e: Exception) {
            return@withContext TrackShareResult.Failed(
                TrackError.ExportFailed(e.message ?: e.javaClass.simpleName),
            )
        } ?: return@withContext TrackShareResult.Failed(TrackError.ExportFailed("这条轨迹已经不存在了"))

        val file = privateGpx(record) ?: run {
            // 还没有定稿文件（记录中，或停止时没生成成功）：现算一份到 cache/share，
            // 绝不写 tracks/ 的定稿文件名——那会把半截数据变成“定稿”
            val points = try {
                store.points(id)
            } catch (e: Exception) {
                return@withContext TrackShareResult.Failed(
                    TrackError.ExportFailed(e.message ?: e.javaClass.simpleName),
                )
            }
            if (points.size < MIN_POINTS_FOR_GPX) {
                return@withContext TrackShareResult.Failed(TrackError.NothingRecorded)
            }
            try {
                val dir = File(context.cacheDir, SHARE_DIR).apply { mkdirs() }
                // 分享用的临时件只留最近一份：这里没有“分享结束”的回调，唯一能保证不越积越多
                // 的办法就是下一次生成前把旧的全部删掉（cache 会被系统回收，但不该指望它）
                dir.listFiles()?.forEach { stale -> stale.delete() }
                val target = File(dir, "${record.name}${TrackPaths.GPX_SUFFIX}")
                target.outputStream().use { sink -> writer.writeTo(sink, record, points, statsOf(record, points)) }
                target
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@withContext TrackShareResult.Failed(
                    TrackError.ExportFailed(e.message ?: e.javaClass.simpleName),
                )
            }
        }
        try {
            // authority 用运行期包名拼：debug 变体是 com.fshake.mapboard.debug，
            // 与 manifest 里的 ${applicationId}.fileprovider 一致
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}${FILE_PROVIDER_SUFFIX}",
                file,
            )
            TrackShareResult.Ready(
                uri = uri.toString(),
                fileName = file.name,
                mimeType = GPX_MIME_TYPE,
            )
        } catch (e: Exception) {
            Timber.w(e, "生成分享链接失败：%s", file.name)
            TrackShareResult.Failed(TrackError.ExportFailed(e.message ?: "无法生成分享链接"))
        }
    }

    /**
     * 导入外部 GPX。
     *
     * 不进 [operationMutex]：它不改会话状态机（只新建一条历史会话），而解析一个大文件
     * 可能几百毫秒到几秒；加锁会让“记录中导入一个 GPX”卡住停止按钮。
     */
    override suspend fun importGpx(uri: String): TrackImportResult = withContext(dispatchers.io) {
        // 读 content uri 与整文件 DOM 解析都必须离开主线程：调用方（TrackViewModel）的作用域
        // 是 Unconfined，几十 MB 的 GPX 在 UI 线程解析会明显卡顿甚至 ANR
        importer.import(uri)
    }

    override suspend fun findUnfinished(): TrackSession? = store.unfinishedSession()

    override suspend fun pointInfo(sessionId: Long, pointIndex: Int): TrackPointInfo? {
        val points = try {
            store.points(sessionId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "读取轨迹点失败，气泡不显示")
            return null
        }
        val point = points.getOrNull(pointIndex) ?: return null
        // 累计距离按全量点重放（与面板总里程同口径），只取需要的那一项
        val distance = TrackMath.cumulativeDistances(points).getOrNull(pointIndex) ?: 0.0
        return TrackPointInfo(
            seq = point.seq,
            timeUtc = point.timeUtc,
            speedMps = point.speedMps,
            altitudeMeters = point.altitudeMeters,
            accuracyMeters = point.accuracyMeters,
            distanceMeters = distance,
        )
    }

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
            // 与 stop() 同口径：不到两个点连不成轨迹，不生成空文件；残留的同名文件也清掉
            runCatching { paths.gpxFile(record.name).delete() }
            runCatching { store.clearGpxFile(record.id) }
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
        // 传感器先停再定稿：定稿要写 GPX，而“最后一条气压读数”不该在文件写完之后还留在界面上
        stopSensors()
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
        // 与“开始记录”配对：这一行给出定稿时的点数与里程，用来判断“是不是丢了一段”
        Timber.i(
            "停止记录：会话 %d，%d 点，%.1f 米",
            record.id,
            finalStats.pointCount,
            finalStats.distanceMeters,
        )

        var finished = record.copy(
            endedAtUtc = endedAtUtc,
            status = TrackStatus.COMPLETED,
            stats = finalStats,
        )
        // 一个点连不成一条轨迹：写出来的是一份 0 条 <trkpt> 的空 GPX，列表却会把它当正常
        // 轨迹、导出还能导出。按 E4 处理：不生成文件，由界面提示。
        if (points.size < MIN_POINTS_FOR_GPX) {
            // 0~1 个点不生成 GPX；如果这之前已经留过一个同名文件（旧版本写的、或上次写一半），
            // 一并删掉——否则列表里那条“没记录到东西的轨迹”仍然显示有文件、还能被分享出去。
            runCatching { paths.gpxFile(finished.name).delete() }
            runCatching { store.clearGpxFile(finished.id) }
            // 再把会话本身软删掉（用户 2026-12-06 裁决，方案 A）：点下开始又立刻停止会在历史里
            // 留下一条 `0 点 · 0 m` 的空条目，用户明确要求“不要留痕”。软删而非物理删：库里
            // 留痕，列表/导出/分享都不再认它，内部按 id 仍读得到。
            runCatching { store.softDelete(finished.id, endedAtUtc) }
                .onFailure { Timber.w(it, "空会话软删失败：%d", finished.id) }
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
        basePressureHpa: Double? = null,
    ) {
        collectJob?.cancel()
        // 气压基准与“最近一条读数”都随新会话重置：留着上一个会话的基准，续记/重开之后
        // 第一个点的相对高差会从旧轨迹的起点算起，直接差出几十米
        pressureBaseHpa = basePressureHpa
        latestBarometer = null
        startSensors()
        // 调试注入器开的自定义 provider 必须排在 gps/fused 之前，否则它会被“一直报同一个
        // 错误坐标但每秒都在回调”的真实 provider 饿死（模拟器实测：100 秒 0 个点）。
        // 真实设备上不存在这个 provider，这条偏好等于没写。
        //
        // 来源策略在记录开始时读一次：记录中改设置不该让“半条轨迹用一种策略、半条用另一种”，
        // 那会让同一条轨迹前后两段的点密度突然变化。距离/间隔同理（否则同一条轨迹会前松后紧）。
        // 三件事共用**同一次**读取：分两次读的话，两次之间改了设置就会得到“新策略 + 旧间隔”的混合口径
        val recordSettings = settingsRepository.settings.value
        val highAccuracyOnly = recordSettings.onlyHighAccuracySource
        val filter = TrackPointFilter(
            minIntervalMs = recordSettings.minRecordIntervalSeconds * 1_000L,
            minDistanceMeters = recordSettings.minRecordDistanceMeters.toDouble(),
            preferredProviders = listOf(TrackDebugProvider.SIMULATED),
            sourcePolicy = if (highAccuracyOnly) {
                SourcePolicy.HIGH_ACCURACY_ONLY
            } else {
                SourcePolicy.PREFER_BEST
            },
        )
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
                    // 续记后的第一颗：必须同时跳过距离并断线，否则里程会虚增、图上会连出一条假线
                    val firstAfterResume = firstPointStartsSegment && !firstAcceptedSeen
                    firstAcceptedSeen = true
                    val breakLine = decision.breakLine || firstAfterResume
                    val skipDistance = decision.skipDistance || firstAfterResume
                    // 气压只在“读数与这个点相差不超过 5 秒”时才带上：传感器停了（省电、被系统
                    // 回收）以后不能拿几分钟前的气压当成此刻的气压，那会让高差曲线出现平台
                    val reading = pressureFor(raw.timeUtc)
                    val delta = reading?.let { current ->
                        val base = pressureBaseHpa ?: current.pressureHpa.also { pressureBaseHpa = it }
                        PressureAltitude.deltaMeters(current.pressureHpa, base)
                    }
                    val point = raw.toTrackPoint(
                        seq = nextSeq,
                        startsSegment = breakLine,
                        skipDistance = skipDistance,
                        pressureHpa = reading?.pressureHpa,
                        pressureDeltaMeters = delta,
                    )
                    if (reading != null && delta != null) {
                        // 面板显示的是“最近一次落库点”的气压，不是传感器最新值：
                        // 传感器每 200 ms 一报，界面没必要跟着抖
                        mutableBarometer.value = BarometerState(
                            pressureHpa = reading.pressureHpa,
                            deltaMeters = delta,
                            timeUtc = reading.timeUtc,
                        )
                    } else {
                        // 读数过期（传感器停报、熄屏被回收）就把状态清空：接口承诺 null 表示
                        // “没有可用读数”，一直留着几分钟前的数字等于骗人
                        mutableBarometer.value = null
                    }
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
                // 协程就此退出，不会再有人调 stop()：状态已经不是 Recording，stop() 会直接返回。
                // 传感器与 GNSS 监听必须在这里注销，否则一直挂到进程结束，界面还继续刷新的
                // 卫星数与气压值——那是“数据库已经写坏了，面板看起来还在正常工作”的假象。
                stopSensors()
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

    private fun LocationSample.toTrackPoint(
        seq: Int,
        startsSegment: Boolean,
        skipDistance: Boolean,
        pressureHpa: Double? = null,
        pressureDeltaMeters: Double? = null,
    ): TrackPoint = TrackPoint(
        seq = seq,
        latitude = latitude,
        longitude = longitude,
        altitudeMeters = altitudeMeters,
        accuracyMeters = accuracyMeters,
        speedMps = speedMps,
        timeUtc = timeUtc,
        startsSegment = startsSegment,
        skipDistance = skipDistance,
        verticalAccuracyMeters = verticalAccuracyMeters,
        pressureHpa = pressureHpa,
        pressureDeltaMeters = pressureDeltaMeters,
    )

    /**
     * 离 [timeUtc] 最近的气压读数；超过 [PRESSURE_MAX_AGE_MS]（含时钟倒退）就算没有。
     *
     * 时间用墙钟两侧对比（传感器读数的时间也是墙钟）：两者都来自 `Instant.now()`，
     * 不需要额外换算；系统时间被改过时会整体偏移，这时宁可丢掉读数也不写一个错的高差。
     */
    private fun pressureFor(timeUtc: Instant): BarometerReading? {
        val reading = latestBarometer ?: return null
        val age = timeUtc.toEpochMilli() - reading.timeUtc.toEpochMilli()
        if (age > PRESSURE_MAX_AGE_MS || age < -PRESSURE_MAX_AGE_MS) {
            return null
        }
        return reading
    }

    /**
     * 起 GNSS 与气压两条收集协程。
     *
     * 两条都只在记录期间订阅：没记录时卫星数与气压没有任何用途，常驻只会白耗电。
     * 任一传感器缺席（平板常见的组合：无 GPS 硬件 + 无气压计）都不影响记录，
     * 只有那一格不显示。
     */
    private fun startSensors() {
        sensorJob?.cancel()
        mutableGnss.value = null
        mutableBarometer.value = null
        sensorJob = scope.launch {
            launch {
                // 不能用 runCatching：它连 CancellationException 一起吞，停记时就会把一次正常
                // 取消记成“流中断”并带整段堆栈（小米14 日志里一天几十条假故障，真问题反而被淹没）。
                try {
                    gnssMonitor.snapshots().collect { snapshot -> mutableGnss.value = snapshot }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "GNSS 状态流中断")
                }
            }
            if (barometerSource.isAvailable()) {
                launch {
                    try {
                        barometerSource.readings().collect { latestBarometer = it }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Timber.w(e, "气压流中断")
                    }
                }
            }
        }
    }

    /** 停掉传感器收集并清空展示状态（停记之后那一格不该还留着最后一条读数）。 */
    private suspend fun stopSensors() {
        sensorJob?.cancelAndJoin()
        sensorJob = null
        latestBarometer = null
        mutableGnss.value = null
        mutableBarometer.value = null
    }

    private companion object {
        /** 会话行统计回写间隔：进程被杀时最多丢 30 秒的“进度”，点行本身逐条落库不丢。 */
        const val STATS_FLUSH_MS = 30_000L

        /** 少于两颗点就没有“轨迹”可言，不生成 GPX（E4）。 */
        const val MIN_POINTS_FOR_GPX = 2

        /** 采点丢弃原因的汇总节拍。 */
        const val DROP_LOG_INTERVAL_MS = 30_000L

        /**
         * 气压读数与点的最大时差：超过它就当“这个点没有气压”。
         *
         * 5 秒是采点下限（2 秒）的两倍半：一次采点偶尔被写库拖慢也不会丢读数，
         * 而传感器不再上报时又能很快停止写高差。
         */
        const val PRESSURE_MAX_AGE_MS = 5_000L

        /** 分享时现算 GPX 的暂存目录（相对 `cacheDir`），与 `tracks/` 严格分开。 */
        const val SHARE_DIR = "share"

        /** FileProvider 的 authority 后缀；manifest 里写的是 `${applicationId}.fileprovider`。 */
        const val FILE_PROVIDER_SUFFIX = ".fileprovider"

        /** GPX 的 MIME：系统分享面板靠它筛能接收的应用。 */
        const val GPX_MIME_TYPE = "application/gpx+xml"
    }
}


