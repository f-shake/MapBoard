package com.fshake.mapboard.data.track

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteStatement
import com.fshake.mapboard.domain.AppDispatchers
import com.fshake.mapboard.domain.model.TrackPoint
import com.fshake.mapboard.domain.model.TrackSession
import com.fshake.mapboard.domain.model.TrackStats
import com.fshake.mapboard.domain.model.TrackStatus
import com.fshake.mapboard.domain.repo.TrackStore
import com.fshake.mapboard.domain.track.TrackSql
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.withContext

/**
 * 轨迹库的行读写。
 *
 * 只做“开库、绑参数、按列顺序解游标”这类机械工作；什么时候建会话、哪些点该丢、
 * 统计怎么累计都属于 `TrackRepositoryImpl` 与 `:domain` 的纯逻辑，这样策略部分
 * 能在 JVM 上测，本类留给设备端验证真实 SQLite 行为。
 *
 * 所有方法切到 [AppDispatchers] 的 IO 调度器：调用方可能正在主线程处理点击，
 * 首次开库与每次提交的 fsync 都不能堵住界面。
 */
@Singleton
class TrackStoreImpl @Inject constructor(
    private val db: TrackDb,
    private val dispatchers: AppDispatchers,
) : TrackStore {

    override suspend fun createSession(name: String, startedAtUtc: Instant): Long =
        withContext(dispatchers.io) {
            inTransaction { database ->
                database.compileStatement(TrackSql.INSERT_SESSION).use { statement ->
                    statement.bindString(1, name)
                    statement.bindLong(2, TrackSql.millis(startedAtUtc))
                    statement.bindString(3, TrackSql.statusValue(recording = true))
                    val rowId = statement.executeInsert()
                    // executeInsert 失败返回 -1（也可能直接抛）；转成带 rowId 的异常，
                    // 让上层统一映射为 TrackError.DatabaseFailed。
                    if (rowId == -1L) {
                        throw IllegalStateException("insert session failed: $rowId")
                    }
                    rowId
                }
            }
        }

    override suspend fun appendPoint(sessionId: Long, point: TrackPoint) {
        withContext(dispatchers.io) {
            inTransaction { database -> bindPointAndInsert(database, sessionId, point) }
        }
    }

    /**
     * 批量落点：**一个事务写完整批**。
     *
     * 导入外部 GPX 时逐点 append 等于逐点提交事务，一万点就是一万次；这里收成一次，
     * 顺带保证“半路失败不留半截轨迹”（要么全在、要么全不在）。
     */
    override suspend fun appendPoints(sessionId: Long, points: List<TrackPoint>) {
        if (points.isEmpty()) {
            return
        }
        withContext(dispatchers.io) {
            inTransaction { database ->
                database.compileStatement(TrackSql.INSERT_POINT).use { statement ->
                    points.forEach { point ->
                        statement.clearBindings()
                        bindPoint(statement, sessionId, point)
                        statement.executeInsert()
                    }
                }
            }
        }
    }

    private fun bindPointAndInsert(database: SQLiteDatabase, sessionId: Long, point: TrackPoint) {
        database.compileStatement(TrackSql.INSERT_POINT).use { statement ->
            bindPoint(statement, sessionId, point)
            statement.executeInsert()
        }
    }

    private fun bindPoint(statement: SQLiteStatement, sessionId: Long, point: TrackPoint) {
        statement.bindLong(1, sessionId)
        statement.bindLong(2, point.seq.toLong())
        statement.bindDouble(3, point.latitude)
        statement.bindDouble(4, point.longitude)
        statement.bindNullableDouble(5, point.altitudeMeters)
        // 库里是 REAL，领域模型是 Float；绑定前统一转成 Double，读回时再收窄。
        statement.bindNullableDouble(6, point.accuracyMeters?.toDouble())
        statement.bindNullableDouble(7, point.speedMps)
        statement.bindLong(8, TrackSql.millis(point.timeUtc))
        statement.bindLong(9, if (point.startsSegment) 1L else 0L)
        statement.bindLong(10, if (point.skipDistance) 1L else 0L)
        statement.bindNullableDouble(11, point.verticalAccuracyMeters?.toDouble())
        statement.bindNullableDouble(12, point.pressureHpa)
        statement.bindNullableDouble(13, point.pressureDeltaMeters)
    }

    override suspend fun updateStats(sessionId: Long, stats: TrackStats) {
        withContext(dispatchers.io) {
            inTransaction { database ->
                database.compileStatement(TrackSql.UPDATE_STATS).use { statement ->
                    statement.bindDouble(1, stats.distanceMeters)
                    statement.bindLong(2, stats.durationMillis)
                    statement.bindLong(3, stats.pointCount.toLong())
                    statement.bindNullableDouble(4, stats.maxSpeedMps)
                    statement.bindDouble(5, stats.ascentMeters)
                    statement.bindLong(6, sessionId)
                    statement.executeUpdateDelete()
                }
            }
        }
    }

    override suspend fun finishSession(sessionId: Long, endedAtUtc: Instant, stats: TrackStats) {
        withContext(dispatchers.io) {
            inTransaction { database ->
                database.compileStatement(TrackSql.FINISH_SESSION).use { statement ->
                    statement.bindString(1, TrackSql.statusValue(recording = false))
                    statement.bindLong(2, TrackSql.millis(endedAtUtc))
                    statement.bindDouble(3, stats.distanceMeters)
                    statement.bindLong(4, stats.durationMillis)
                    statement.bindLong(5, stats.pointCount.toLong())
                    statement.bindNullableDouble(6, stats.maxSpeedMps)
                    statement.bindDouble(7, stats.ascentMeters)
                    statement.bindLong(8, sessionId)
                    statement.executeUpdateDelete()
                }
            }
        }
    }

    override suspend fun reopenSession(sessionId: Long) {
        withContext(dispatchers.io) {
            inTransaction { database ->
                database.compileStatement(TrackSql.REOPEN_SESSION).use { statement ->
                    statement.bindString(1, TrackSql.statusValue(recording = true))
                    statement.bindLong(2, sessionId)
                    statement.executeUpdateDelete()
                }
            }
        }
    }

    override suspend fun clearGpxFile(sessionId: Long) {
        withContext(dispatchers.io) {
            inTransaction { database ->
                database.compileStatement(TrackSql.CLEAR_GPX).use { statement ->
                    statement.bindLong(1, sessionId)
                    statement.executeUpdateDelete()
                }
            }
        }
    }

    override suspend fun attachGpxFile(sessionId: Long, fileName: String, writtenAtUtc: Instant) {
        withContext(dispatchers.io) {
            inTransaction { database ->
                database.compileStatement(TrackSql.ATTACH_GPX).use { statement ->
                    statement.bindString(1, fileName)
                    statement.bindLong(2, TrackSql.millis(writtenAtUtc))
                    statement.bindLong(3, sessionId)
                    statement.executeUpdateDelete()
                }
            }
        }
    }

    override suspend fun sessions(): List<TrackSession> = withContext(dispatchers.io) {
        db.prepare().rawQuery(TrackSql.SELECT_LIST, null).use { cursor ->
            val result = ArrayList<TrackSession>(cursor.count)
            while (cursor.moveToNext()) {
                result.add(readSession(cursor))
            }
            result
        }
    }

    override suspend fun session(id: Long): TrackSession? = withContext(dispatchers.io) {
        db.prepare().rawQuery(TrackSql.SELECT_BY_ID, arrayOf(id.toString())).use { cursor ->
            // SELECT_BY_ID 不过滤 deleted_at_utc：软删的会话仍要能被内部读到（例如重试生成文件）。
            if (cursor.moveToFirst()) readSession(cursor) else null
        }
    }

    override suspend fun points(sessionId: Long): List<TrackPoint> = withContext(dispatchers.io) {
        db.prepare().rawQuery(TrackSql.SELECT_POINTS, arrayOf(sessionId.toString())).use { cursor ->
            val result = ArrayList<TrackPoint>(cursor.count)
            while (cursor.moveToNext()) {
                result.add(readPoint(cursor))
            }
            result
        }
    }

    override suspend fun unfinishedSession(): TrackSession? = withContext(dispatchers.io) {
        db.prepare().rawQuery(TrackSql.SELECT_UNFINISHED, null).use { cursor ->
            if (cursor.moveToFirst()) readSession(cursor) else null
        }
    }

    override suspend fun softDelete(sessionId: Long, deletedAtUtc: Instant) {
        withContext(dispatchers.io) {
            inTransaction { database ->
                database.compileStatement(TrackSql.SOFT_DELETE).use { statement ->
                    statement.bindLong(1, TrackSql.millis(deletedAtUtc))
                    statement.bindLong(2, sessionId)
                    statement.executeUpdateDelete()
                }
            }
        }
    }

    override suspend fun pointCount(sessionId: Long): Long = withContext(dispatchers.io) {
        db.prepare().rawQuery(TrackSql.SELECT_POINT_COUNT, arrayOf(sessionId.toString())).use { cursor ->
            // COUNT(*) 一定有一行；游标为空只可能是语句被改坏，按 0 处理而不是崩。
            if (cursor.moveToFirst()) cursor.getLong(0) else 0L
        }
    }

    override suspend fun sessionNames(): Set<String> = withContext(dispatchers.io) {
        db.prepare().rawQuery(TrackSql.SELECT_NAMES, null).use { cursor ->
            val result = LinkedHashSet<String>()
            while (cursor.moveToNext()) {
                result.add(cursor.getString(0))
            }
            result
        }
    }

    override fun consumeDatabaseReset(): Boolean = db.consumeResetFlag()

    /**
     * 解一行会话，严格按 [TrackSql.SessionColumns.ALL] 的顺序：
     * 0 id、1 name、2 started、3 ended、4 status、5 distance、6 duration、7 point_count、
     * 8 max_speed、9 ascent、10 gpx_file，另有两列不映射进 [TrackSession]。
     */
    private fun readSession(cursor: Cursor): TrackSession = TrackSession(
        id = cursor.getLong(0),
        name = cursor.getString(1),
        startedAtUtc = TrackSql.instant(cursor.getLong(2)),
        endedAtUtc = cursor.nullableLong(3)?.let { TrackSql.instant(it) },
        status = statusOf(cursor.getString(4)),
        stats = TrackStats(
            pointCount = cursor.getInt(7),
            distanceMeters = cursor.getDouble(5),
            durationMillis = cursor.getLong(6),
            // 这三项在库里没有列：当前速度与平均速度由读点后现算，最后精度只在录制态用。
            currentSpeedMps = null,
            maxSpeedMps = cursor.nullableDouble(8),
            avgSpeedMps = null,
            ascentMeters = cursor.getDouble(9),
            lastAccuracyMeters = null,
        ),
        gpxFile = cursor.nullableString(10),
        // 11 gpx_written_at、12 deleted_at 不在 TrackSession 里：
        // 前者是落盘审计信息，后者只用于列表过滤。
    )

    /**
     * 解一个点，严格按 [TrackSql.PointColumns.ALL] 的顺序：
     * 0 session_id、1 seq、2 lat、3 lon、4 ele、5 accuracy、6 speed、7 time、8 starts_segment、
     * 9 skip_distance、10 vacc、11 pressure_hpa、12 pressure_delta_m。
     */
    private fun readPoint(cursor: Cursor): TrackPoint = TrackPoint(
        seq = cursor.getInt(1),
        latitude = cursor.getDouble(2),
        longitude = cursor.getDouble(3),
        altitudeMeters = cursor.nullableDouble(4),
        accuracyMeters = cursor.nullableFloat(5),
        speedMps = cursor.nullableDouble(6),
        timeUtc = TrackSql.instant(cursor.getLong(7)),
        startsSegment = cursor.getInt(8) != 0,
        skipDistance = cursor.getInt(9) != 0,
        verticalAccuracyMeters = cursor.nullableFloat(10),
        pressureHpa = cursor.nullableDouble(11),
        pressureDeltaMeters = cursor.nullableDouble(12),
    )

    /**
     * 库里存的是与枚举同名的字符串；只认 `RECORDING`，其它（含未知值）都按已完成处理，
     * 这样旧版本写下的新状态不会让读取直接崩。
     */
    private fun statusOf(value: String?): TrackStatus =
        if (value == TrackSql.statusValue(recording = true)) {
            TrackStatus.RECORDING
        } else {
            TrackStatus.COMPLETED
        }

    /**
     * 写操作统一走事务。
     *
     * 单条 INSERT 本来就有隐式事务，显式包一层是为了让批量导入历史轨迹能复用同一个入口，
     * 也保证“改统计 / 收尾”这类多列更新要么全成要么全不成。
     */
    private fun <T> inTransaction(block: (SQLiteDatabase) -> T): T {
        val database = db.prepare()
        database.beginTransaction()
        return try {
            val result = block(database)
            database.setTransactionSuccessful()
            result
        } finally {
            database.endTransaction()
        }
    }

    private fun Cursor.nullableLong(index: Int): Long? = if (isNull(index)) null else getLong(index)

    private fun Cursor.nullableDouble(index: Int): Double? = if (isNull(index)) null else getDouble(index)

    private fun Cursor.nullableFloat(index: Int): Float? = if (isNull(index)) null else getFloat(index)

    private fun Cursor.nullableString(index: Int): String? = if (isNull(index)) null else getString(index)

    private fun SQLiteStatement.bindNullableDouble(index: Int, value: Double?) {
        if (value == null) bindNull(index) else bindDouble(index, value)
    }
}

