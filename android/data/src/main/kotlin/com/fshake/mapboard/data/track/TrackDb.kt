package com.fshake.mapboard.data.track

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteDatabaseCorruptException
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import com.fshake.mapboard.domain.track.TrackSql
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import timber.log.Timber

/**
 * 轨迹库的打开、建表与版本处理。
 *
 * 构造时不碰磁盘：Hilt 的单例图在冷启动阶段构建，真正的开库与建表推迟到
 * [prepare] 第一次被调用，避免把一次建库/迁移的 IO 塞进不相关的启动路径。
 *
 * 库文件放在 `files/tracks/tracks.db`（[TrackPaths.databaseFile]）而不是默认的
 * 应用 `databases/` 目录：与 GPX 同目录才能一次 `run-as` 拷出来对账，诊断页的
 * “轨迹库大小”也才与这里读的是同一个文件。
 */
@Singleton
class TrackDb @Inject constructor(
    @ApplicationContext context: Context,
    private val paths: TrackPaths,
) : SQLiteOpenHelper(
    context,
    paths.databaseFile.absolutePath,
    null,
    TrackSql.DATABASE_VERSION,
) {

    /**
     * 惰性打开的可写库。
     *
     * `writableDatabase` 本身也是惰性的，这里再包一层是为了让“打开”这件事有明确入口：
     * 只有 [prepare] 会触发建库，构造 TrackDb 不会。
     */
    private val database: SQLiteDatabase by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        writableDatabase.also { opened ->
            // 只在真正打开的那一次记一行：prepare() 每次查询都会被调用，逐次打日志会淹掉日志文件
            Timber.i("轨迹库就绪：%s version=%d", paths.databaseFile.absolutePath, opened.version)
        }
    }

    /** 最近一次打开是否发生过“库损坏 → 删库重建”；由仓储取走并提示一次。 */
    @Volatile
    private var resetHappened = false

    /** 取走“刚重建过库”的标记（只提示一次）。 */
    fun consumeResetFlag(): Boolean = resetHappened.also { resetHappened = false }

    /** 取得可写库；第一次调用时才真正打开文件并执行建表。 */
    fun prepare(): SQLiteDatabase {
        // 库文件在自定义目录下，SQLite 不会替我们建父目录；先建一次（幂等）。
        paths.ensureTracksDir()
        return try {
            database
        } catch (e: SQLiteException) {
            // 库文件损坏（断电、磁盘坏块）：不重建的话轨迹功能永久不可用，界面上只有反复报错。
            // 重建只丢库里的会话索引，`tracks/` 下的 GPX 文件仍在。其它 SQLite 异常（权限、
            // 空间不足）照常抛出去，删库不能用于掩盖它们。
            if (!isCorruption(e)) throw e
            Timber.e(e, "轨迹库损坏，删库重建（库内会话索引丢失，GPX 文件仍在 tracks/）")
            resetHappened = true
            rebuildFromScratch()
            database
        }
    }

    /** 关掉当前连接并删掉库文件（含 WAL），下一次访问会重新建表。 */
    private fun rebuildFromScratch() {
        runCatching { close() }.onFailure { Timber.w(it, "关闭损坏的轨迹库失败") }
        SQLITE_SIDE_FILES.forEach { suffix ->
            val file = File(paths.databaseFile.absolutePath + suffix)
            if (file.exists() && !file.delete()) {
                Timber.w("删除损坏的库文件失败：%s", file.name)
            }
        }
    }

    /** 判断是不是“文件结构坏了”这一类异常：只有这些才值得删库重建。 */
    private fun isCorruption(e: SQLiteException): Boolean {
        if (e is SQLiteDatabaseCorruptException) return true
        val message = e.message.orEmpty().lowercase()
        return CORRUPTION_MARKERS.any { message.contains(it) }
    }

    /**
     * 每次打开连接时设置 PRAGMA。
     *
     * 必须放在这里而不是 [onCreate]：`SQLiteOpenHelper` 把 `onCreate` 包在事务里，
     * 而 `PRAGMA journal_mode=WAL` 不能在事务内切换日志模式（会抛
     * “cannot change into wal mode from within a transaction”）。`onConfigure`
     * 在事务之前执行，改日志模式才合法；另外 `synchronous` 只对当前连接生效，
     * 进程重启后再打开也必须重新设置，这个回调每次打开都会走。
     */
    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        TrackSql.PRAGMAS.forEach { statement ->
            // PRAGMA 被 ROM 拒绝不该让整个开库失败：先 WAL 再 synchronous，各自兜底记录。
            runCatching {
                if (statement.contains("journal_mode", ignoreCase = true)) {
                    // journal_mode 是带结果集的 PRAGMA：`execSQL` 走 executeForChangedRowCount，
                    // 部分 ROM 上会抛 “execSQL() does not return a result”，必须用查询读一行。
                    // 切不过去时继续用默认日志模式也能工作，只是提交更慢，所以不在这里失败。
                    db.rawQuery(statement, null).use { it.moveToFirst() }
                } else {
                    db.execSQL(statement)
                }
            }.onFailure { Timber.w(it, "设置 %s 失败，继续用默认值", statement) }
        }
    }

    /**
     * 首次建库。
     *
     * 只建表：PRAGMA 见 [onConfigure]（原因同上，事务内不能改日志模式）。
     */
    override fun onCreate(db: SQLiteDatabase) {
        TrackSql.CREATE_STATEMENTS.forEachIndexed { index, statement ->
            try {
                db.execSQL(statement)
            } catch (e: Exception) {
                // 建表失败一定要带着“第几条”抛出去：只说 syntax error 根本对不上是哪个表
                throw IllegalStateException("建表失败（第 ${index + 1} 条）：${statement.take(80)}", e)
            }
        }
        Timber.i("轨迹库建表完成：%d 条语句", TrackSql.CREATE_STATEMENTS.size)
    }

    /**
     * 升级库结构。
     *
     * 逐级 ALTER，不重建：会话行与点行都是用户数据，重建等于把历史轨迹全删掉（GPX 文件还在
     * `tracks/` 里，但列表来自库，界面上就是“轨迹全没了”）。设备上确实踩过一次：v1 → v2
     * 时按“重建更省事”处理，14:53~15:23 的会话从列表里消失了。
     *
     * 表结构认得比代码新的库（高版本 MapBoard 写过）无法安全解读，仍按 [onDowngrade] 的口径重建。
     */
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        var version = oldVersion
        if (version < 2) {
            // v2 多了一列 starts_segment：换定位来源的点要标成分段起点，统计据此跳过那一跳
            db.execSQL(TrackSql.ADD_STARTS_SEGMENT)
            version = 2
        }
        if (version < 3) {
            // v3 三列：垂直精度 + 气压绝对值 + 相对首点高差。一条一条 ALTER，
            // 历史点保留、新列为 NULL（老设备没有这两个传感器，NULL 就是事实）
            TrackSql.UPGRADE_V2_TO_V3.forEach(db::execSQL)
            version = 3
        }
        if (version < 4) {
            // v4：把“跳过距离”从 starts_segment 拆成独立列，并把老数据回填成一致
            TrackSql.UPGRADE_V3_TO_V4.forEach(db::execSQL)
            version = 4
        }
        if (version > TrackSql.DATABASE_VERSION) {
            // 走不到：oldVersion 一定小于 newVersion == DATABASE_VERSION。留着是为了让“未来加
            // 一列忘了写 ALTER”变成这里的一句话，而不是一次静默的数据丢失。
            rebuild(db)
        }
    }

    /**
     * 库的版本比代码新（降级安装）。
     *
     * 默认实现直接抛 `SQLiteException`，会让应用一启动就崩；按与 [onUpgrade] 相同的口径
     * 重建，让轨迹功能至少可用，用户数据文件（GPX）不受影响。
     */
    override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        rebuild(db)
    }

    /** 丢掉两张表并按当前版本重建；索引随表一起删，建表语句会重新创建它。 */
    private fun rebuild(db: SQLiteDatabase) {
        TrackSql.DROP_STATEMENTS.forEach(db::execSQL)
        TrackSql.CREATE_STATEMENTS.forEach(db::execSQL)
    }

    private companion object {
        /**
         * 库文件本体 + 三种附属文件。
         *
         * 除了 WAL 的 `-wal`/`-shm` 还必须删 `-journal`：`onConfigure` 容忍
         * `journal_mode=WAL` 切换失败（部分 ROM 会拒），那种机器上崩溃会留下回滚日志；
         * 只删主库文件的话，残留的 `-journal` 会在下次打开时被当成热日志回滚。
         */
        val SQLITE_SIDE_FILES = listOf("", "-wal", "-shm", "-journal")

        /** SQLite 报“库坏了”时的几种措辞（ROM 之间不完全一致，一律按小写比对）。 */
        val CORRUPTION_MARKERS = listOf("malformed", "not a database", "corrupt", "file is encrypted")
    }
}
