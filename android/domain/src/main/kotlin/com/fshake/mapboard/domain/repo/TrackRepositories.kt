package com.fshake.mapboard.domain.repo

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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import java.time.Instant

/** 系统定位的可用性。界面要据此区分“没权限”“定位关了”“设备不支持”。 */
sealed interface LocationAvailability {

    data class Available(val providers: List<String>) : LocationAvailability

    /** 一个 provider 都没有：设备不支持。 */
    data object NoProvider : LocationAvailability

    /** 有 provider 但全部被关掉：提示去打开定位。 */
    data object AllDisabled : LocationAvailability

    /** 查不出来（非 Android 环境 / 测试替身）。 */
    data object Unknown : LocationAvailability
}

/**
 * 定位采样源。
 *
 * 冷流：收集即注册监听、取消即注销；[availability] 是一次性查询，不订阅。
 * 实现方负责把 `LocationManager` 的多个 provider 归一成同一个流（D91：
 * 不能只注册首选 provider）。
 */
interface LocationSource {

    fun samples(): Flow<LocationSample>

    fun availability(): LocationAvailability
}

/**
 * 气压计读数源。
 *
 * 冷流：收集即注册传感器监听、取消即注销；无传感器时流立即结束、[isAvailable] 为 false。
 * 与 [LocationSource] 分开：气压采样频率与定位无关，而且允许“有定位、无气压”。
 */
interface BarometerSource {

    fun readings(): Flow<BarometerReading>

    fun isAvailable(): Boolean
}

/**
 * GNSS 卫星状态源。
 *
 * 只用于展示“可视 / 定解”两个数，不参与采点判定（卫星多不等于定位准）。
 * 无 GPS 硬件时 [isAvailable] 为 false，界面据此整格不显示——画一个 0 会让人以为设备坏了。
 */
interface GnssMonitor {

    fun snapshots(): Flow<GnssSnapshot?>

    fun isAvailable(): Boolean
}

/**
 * 轨迹库的读写。
 *
 * 只做行操作，不做策略：什么时候建会话、点该怎么过滤、统计怎么算，都在
 * `TrackRepository` 与 `:domain/track` 的纯逻辑里，这样那部分能在 JVM 上测。
 */
interface TrackStore {

    suspend fun createSession(name: String, startedAtUtc: Instant): Long

    suspend fun appendPoint(sessionId: Long, point: TrackPoint)

    /**
     * 批量落点：实现必须**一个事务写完整批**。
     *
     * 导入外部 GPX 时逐点 append 等于逐点提交事务（一万点就是一万次 fsync），
     * 批量入口把这件事收成一次。
     */
    suspend fun appendPoints(sessionId: Long, points: List<TrackPoint>)

    suspend fun updateStats(sessionId: Long, stats: TrackStats)

    suspend fun finishSession(sessionId: Long, endedAtUtc: Instant, stats: TrackStats)

    /** 把已定稿的会话改回“记录中”（续记）：`ended_at` 清空。 */
    suspend fun reopenSession(sessionId: Long)

    suspend fun attachGpxFile(sessionId: Long, fileName: String, writtenAtUtc: Instant)

    /** 清掉会话上的文件列：点数不足把残留 GPX 删掉时必须同步，否则库里仍写着“有文件”。 */
    suspend fun clearGpxFile(sessionId: Long)

    suspend fun sessions(): List<TrackSession>

    suspend fun session(id: Long): TrackSession?

    suspend fun points(sessionId: Long): List<TrackPoint>

    suspend fun unfinishedSession(): TrackSession?

    /** 软删：置 `deleted_at_utc`，点行保留。 */
    suspend fun softDelete(sessionId: Long, deletedAtUtc: Instant)

    suspend fun pointCount(sessionId: Long): Long

    /** 已有会话名，用于同一秒内两次开始时去重。 */
    suspend fun sessionNames(): Set<String>

    /**
     * 最近一次打开库时是否发生过“损坏 → 删库重建”；取走即清零（只提示一次）。
     *
     * 它不是“查询”，而是“交接一个事实”：重建丢的是库里的会话索引，`tracks/` 下的 GPX
     * 文件还在，用户必须知道这件事，否则会以为轨迹被删了。
     */
    fun consumeDatabaseReset(): Boolean
}

/**
 * 记录与文件的对外入口。
 *
 * 实现方自己持有协程作用域：Activity 销毁不影响记录；前台服务只负责把进程留住。
 */
interface TrackRepository {

    val session: StateFlow<TrackSessionState>

    val stats: StateFlow<TrackStats?>

    /** 最近一次原始采样（蓝点用，不受过滤影响）。 */
    val marker: StateFlow<LocationSample?>

    /**
     * 最近一个**真的落库了**的点（已经过采点策略过滤）。
     *
     * 叠加层必须跟着它而不是 [marker]：原始采样里有被丢掉的那些——被拒的静止漂移、
     * 精度太差的点、以及“另一个来源在几千公里外”的假点。拿原始采样画线会画出一条
     * 根本不存在的跨洲长线，拿它算 km/h 会让色带两端直接飞到几百万（设备实测过）。
     *
     * 与库里的行一一对应，所以 [TrackPoint.startsSegment] 也能直接用来断线。
     */
    val acceptedPoint: StateFlow<TrackPoint?>

    val notice: StateFlow<TrackNotice?>

    /**
     * 记录中的 GNSS 卫星状态；不在记录时为 null。
     *
     * 只在记录期间订阅系统的 `GnssStatus`：没在记录时卫星数没有任何用途，常驻订阅
     * 只会白耗电；停记即清空，界面据此让那一格消失。
     */
    val gnss: StateFlow<GnssSnapshot?>

    /**
     * 记录中最近一次气压读数与相对首点的高差；null = 不在记录、无传感器或读数过期。
     *
     * 与 [gnss] 不同，这一项**没有值时界面整格不显示**：气压是“有就炫、没有也正常”的
     * 附加信息，画一个空框只会让用户以为传感器坏了。
     */
    val barometer: StateFlow<BarometerState?>

    suspend fun start(): TrackStartResult

    suspend fun stop(): TrackStopResult

    /** 接着未结束的会话继续记。 */
    suspend fun resume(): TrackStartResult

    /**
     * 接着**指定的一条已停止轨迹**继续记（用户 2026-12-06 要求）。
     *
     * 与无参 [resume] 的区别：那条只认崩溃留下的未结束会话，这条是用户主动挑一条历史轨迹接着走。
     * 两者共用同一套重放与分段逻辑，状态都会被改回“记录中”。
     */
    suspend fun resume(id: Long): TrackStartResult

    /** 把未结束的会话直接收尾（不继续记），用于“结束并生成”。 */
    suspend fun finishLeftover(): TrackFinishResult

    fun dismissNotice()

    /**
     * 投递一条一次性提示。
     *
     * 前台服务只能拿到接口，而“服务被系统超时停掉”这类提示必须由服务发出，
     * 所以接口要留一个写入口；读取仍走 [notice]。
     */
    fun postNotice(notice: TrackNotice)

    suspend fun list(): List<TrackSession>

    suspend fun load(id: Long): TrackLoadResult

    /**
     * 取一条轨迹里第 [pointIndex] 个点的详情（气泡用）。
     *
     * 累计距离按库里全部点重放，所以与面板总里程同口径。索引越界、会话不存在都返回 null：
     * 点轨迹是“有空就试一下”的操作，查不到只是不弹气泡，不该变成一次错误提示。
     */
    suspend fun pointInfo(sessionId: Long, pointIndex: Int): TrackPointInfo?

    suspend fun delete(id: Long): TrackDeleteResult

    suspend fun export(id: Long, target: ExportTarget): TrackExportResult

    /**
     * 准备“分享”一份 GPX：返回一个可以交给其他应用的 `content://` uri。
     *
     * 与 [export] 分开：导出是用户自己挑位置存文件，分享是把文件临时交给别的应用（微信、
     * 邮件）。有定稿文件就分享私有那份；没有（记录中、或停止时没生成成功）就现算一份到
     * `cache/share/`——**不能**落到 `tracks/` 的定稿文件名上，那会让半截数据变成“定稿”。
     */
    suspend fun share(id: Long): TrackShareResult

    /**
     * 已结束但文件没生成成功时，只重生成私有 GPX（不改会话状态）。
     *
     * 磁盘满这类失败会留下“库里有数据、文件没落盘”的会话，面板必须能单独重试，
     * 而不是逼用户重记一遍。
     */
    suspend fun retryGpx(id: Long): TrackFinishResult

    /**
     * 从系统文件选择器给的 uri 导入一份 GPX，成为一个历史会话。
     *
     * 为什么不只当“临时叠加”显示：用户从别的 App 拿到的 GPX 往往就是他要长期留着的轨迹，
     * 只画一次、退出就没了等于白导。导入后它会出现在历史列表里，可继续导出/分享/删除。
     */
    suspend fun importGpx(uri: String): TrackImportResult

    /** 进入 App 时扫一次，找出崩溃留下的未结束会话。 */
    suspend fun findUnfinished(): TrackSession?

    /** 服务被销毁时回调，保证“停止 + 生成文件”不被打断。 */
    suspend fun onServiceStopped()
}

/** 导出目标：系统文件选择器给的 uri。 */
data class ExportTarget(val uri: String)

sealed interface TrackStartResult {

    data object Started : TrackStartResult

    data object AlreadyRecording : TrackStartResult

    data class Failed(val error: TrackError) : TrackStartResult
}

sealed interface TrackStopResult {

    /** [gpxWritten] 为假表示会话已定稿但文件没生成（磁盘满等），面板要能重试。 */
    data class Stopped(val session: TrackSession, val gpxWritten: Boolean) : TrackStopResult

    /** 本来就没在记录。重复点停止不算错误。 */
    data object Nothing : TrackStopResult

    data class Failed(val error: TrackError) : TrackStopResult
}

sealed interface TrackFinishResult {

    data class Finished(val session: TrackSession, val gpxWritten: Boolean) : TrackFinishResult

    data class Failed(val error: TrackError) : TrackFinishResult
}

sealed interface TrackLoadResult {

    data class Loaded(val geometry: TrackGeometry) : TrackLoadResult

    data class Failed(val error: TrackError) : TrackLoadResult
}

sealed interface TrackDeleteResult {

    data object Deleted : TrackDeleteResult

    data class Failed(val error: TrackError) : TrackDeleteResult
}

sealed interface TrackExportResult {

    data object Exported : TrackExportResult

    data class Failed(val error: TrackError) : TrackExportResult
}

/** 分享用的文件句柄：界面拿它去发 `ACTION_SEND`。 */
sealed interface TrackShareResult {
    data class Ready(
        val uri: String,
        val fileName: String,
        val mimeType: String,
    ) : TrackShareResult

    data class Failed(val error: TrackError) : TrackShareResult
}

/** 导入 GPX 的结果。 */
sealed interface TrackImportResult {

    data class Imported(
        val sessionId: Long,
        val name: String,
        val pointCount: Int,
    ) : TrackImportResult

    data class Failed(val error: TrackError) : TrackImportResult
}
