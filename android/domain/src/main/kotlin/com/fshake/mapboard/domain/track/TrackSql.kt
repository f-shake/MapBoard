package com.fshake.mapboard.domain.track

import java.time.Instant

/**
 * 轨迹库的 SQL 与列名。
 *
 * 放在 `:domain` 是有意的：本仓库没有 Robolectric / instrumentation，
 * `SQLiteDatabase` 只能在设备上跑。把语句与映射抽成纯常量/纯函数，
 * 至少能让“建表与插入的列对不上”“软删谓词写漏了”这类错误在 JVM 单测里暴露。
 */
object TrackSql {

    const val DB_NAME: String = "tracks.db"

    const val DATABASE_VERSION: Int = 4

    const val TABLE_SESSION: String = "track_session"
    const val TABLE_POINT: String = "track_point"

    /** WAL 让“进程被杀不丢已提交事务”，`NORMAL` 比 `FULL` 少一次 fsync 且足够。 */
    val PRAGMAS: List<String> = listOf(
        "PRAGMA journal_mode=WAL",
        "PRAGMA synchronous=NORMAL",
    )

    object SessionColumns {
        const val ID = "id"
        const val NAME = "name"
        const val STARTED_AT = "started_at_utc"
        const val ENDED_AT = "ended_at_utc"
        const val STATUS = "status"
        const val DISTANCE = "distance_m"
        const val DURATION = "duration_ms"
        const val POINT_COUNT = "point_count"
        const val MAX_SPEED = "max_speed_mps"
        const val ASCENT = "ascent_m"
        const val GPX_FILE = "gpx_file"
        const val GPX_WRITTEN_AT = "gpx_written_at_utc"
        const val DELETED_AT = "deleted_at_utc"

        /** 列表与详情共用的投影，顺序即游标下标。 */
        val ALL: List<String> = listOf(
            ID,
            NAME,
            STARTED_AT,
            ENDED_AT,
            STATUS,
            DISTANCE,
            DURATION,
            POINT_COUNT,
            MAX_SPEED,
            ASCENT,
            GPX_FILE,
            GPX_WRITTEN_AT,
            DELETED_AT,
        )
    }

    object PointColumns {
        const val SESSION_ID = "session_id"
        const val SEQ = "seq"
        const val LAT = "lat"
        const val LON = "lon"
        const val ELE = "ele_m"
        const val ACCURACY = "accuracy_m"
        const val SPEED = "speed_mps"
        const val TIME = "time_utc"

        /** 1 = 这个点在图上要断线（GPX 断段、叠加层不连线）。 */
        const val STARTS_SEGMENT = "starts_segment"

        /** 1 = 这个点跳过与上一点的距离（换来源时两点不可比）；v4 新增，与断线分开。 */
        const val SKIP_DISTANCE = "skip_distance"

        /** 垂直精度（米），v3 新增；null = provider 没报。 */
        const val VERTICAL_ACCURACY = "vacc_m"

        /** 绝对气压（hPa），v3 新增；null = 无传感器或读数过期。 */
        const val PRESSURE_HPA = "pressure_hpa"

        /** 相对本会话首个气压点的高差（米），v3 新增。 */
        const val PRESSURE_DELTA = "pressure_delta_m"

        val ALL: List<String> = listOf(
            SESSION_ID,
            SEQ,
            LAT,
            LON,
            ELE,
            ACCURACY,
            SPEED,
            TIME,
            STARTS_SEGMENT,
            SKIP_DISTANCE,
            VERTICAL_ACCURACY,
            PRESSURE_HPA,
            PRESSURE_DELTA,
        )
    }

    val CREATE_STATEMENTS: List<String> = listOf(
        """
        CREATE TABLE $TABLE_SESSION (
            ${SessionColumns.ID} INTEGER PRIMARY KEY AUTOINCREMENT,
            ${SessionColumns.NAME} TEXT NOT NULL,
            ${SessionColumns.STARTED_AT} INTEGER NOT NULL,
            ${SessionColumns.ENDED_AT} INTEGER,
            ${SessionColumns.STATUS} TEXT NOT NULL,
            ${SessionColumns.DISTANCE} REAL NOT NULL DEFAULT 0,
            ${SessionColumns.DURATION} INTEGER NOT NULL DEFAULT 0,
            ${SessionColumns.POINT_COUNT} INTEGER NOT NULL DEFAULT 0,
            ${SessionColumns.MAX_SPEED} REAL,
            ${SessionColumns.ASCENT} REAL NOT NULL DEFAULT 0,
            ${SessionColumns.GPX_FILE} TEXT,
            ${SessionColumns.GPX_WRITTEN_AT} INTEGER,
            ${SessionColumns.DELETED_AT} INTEGER
        )
        """.trimIndent(),
        """
        CREATE TABLE $TABLE_POINT (
            ${PointColumns.SESSION_ID} INTEGER NOT NULL,
            ${PointColumns.SEQ} INTEGER NOT NULL,
            ${PointColumns.LAT} REAL NOT NULL,
            ${PointColumns.LON} REAL NOT NULL,
            ${PointColumns.ELE} REAL,
            ${PointColumns.ACCURACY} REAL,
            ${PointColumns.SPEED} REAL,
            ${PointColumns.TIME} INTEGER NOT NULL,
            ${PointColumns.STARTS_SEGMENT} INTEGER NOT NULL DEFAULT 0,
            ${PointColumns.SKIP_DISTANCE} INTEGER NOT NULL DEFAULT 0,
            ${PointColumns.VERTICAL_ACCURACY} REAL,
            ${PointColumns.PRESSURE_HPA} REAL,
            ${PointColumns.PRESSURE_DELTA} REAL,
            PRIMARY KEY (${PointColumns.SESSION_ID}, ${PointColumns.SEQ})
        )
        """.trimIndent(),
        "CREATE INDEX idx_session_started ON $TABLE_SESSION(${SessionColumns.STARTED_AT} DESC)",
    )

    /** 版本不匹配时重建：先删点表再删会话表，与建表顺序相反，为以后加外键留余地。 */
    val DROP_STATEMENTS: List<String> = listOf(
        "DROP TABLE IF EXISTS $TABLE_POINT",
        "DROP TABLE IF EXISTS $TABLE_SESSION",
    )

    /**
     * v1 → v2 的增量升级：补上 `starts_segment` 列。
     *
     * 单独放成常量是为了让“升级不重建”这件事能在 JVM 单测里被检查到——真跑
     * `onUpgrade` 需要 Android 的 `SQLiteDatabase`，本仓库没有 Robolectric。
     */
    val ADD_STARTS_SEGMENT: String =
        "ALTER TABLE $TABLE_POINT ADD COLUMN ${PointColumns.STARTS_SEGMENT} INTEGER NOT NULL DEFAULT 0"

    /** v2 → v3 的三条增量列：一条一条写，升级时按顺序执行，绝不重建表。 */
    val ADD_VERTICAL_ACCURACY: String =
        "ALTER TABLE $TABLE_POINT ADD COLUMN ${PointColumns.VERTICAL_ACCURACY} REAL"

    val ADD_PRESSURE_HPA: String =
        "ALTER TABLE $TABLE_POINT ADD COLUMN ${PointColumns.PRESSURE_HPA} REAL"

    val ADD_PRESSURE_DELTA: String =
        "ALTER TABLE $TABLE_POINT ADD COLUMN ${PointColumns.PRESSURE_DELTA} REAL"

    /** v3 → v4：把“跳过距离”从 `starts_segment` 里拆出来。 */
    val ADD_SKIP_DISTANCE: String =
        "ALTER TABLE $TABLE_POINT ADD COLUMN ${PointColumns.SKIP_DISTANCE} INTEGER NOT NULL DEFAULT 0"

    /**
     * v3 → v4 的回填：老数据的 `starts_segment` 同时意味着“跳过距离”，
     * 不补这一步会把这些点的距离算进里程（长轨迹上会虚增几公里）。
     */
    val BACKFILL_SKIP_DISTANCE: String =
        "UPDATE $TABLE_POINT SET ${PointColumns.SKIP_DISTANCE} = ${PointColumns.STARTS_SEGMENT}"

    val UPGRADE_V3_TO_V4: List<String> = listOf(
        ADD_SKIP_DISTANCE,
        BACKFILL_SKIP_DISTANCE,
    )

    /** v2 → v3 的升级语句序列；`TrackDb.onUpgrade` 逐条执行。 */
    val UPGRADE_V2_TO_V3: List<String> = listOf(
        ADD_VERTICAL_ACCURACY,
        ADD_PRESSURE_HPA,
        ADD_PRESSURE_DELTA,
    )

    val INSERT_SESSION: String =
        "INSERT INTO $TABLE_SESSION (${SessionColumns.NAME}, ${SessionColumns.STARTED_AT}, " +
            "${SessionColumns.STATUS}) VALUES (?, ?, ?)"

    val INSERT_POINT: String =
        "INSERT INTO $TABLE_POINT (${PointColumns.ALL.joinToString(", ")}) " +
            "VALUES (${PointColumns.ALL.joinToString(", ") { "?" }})"

    val UPDATE_STATS: String =
        "UPDATE $TABLE_SESSION SET ${SessionColumns.DISTANCE} = ?, ${SessionColumns.DURATION} = ?, " +
            "${SessionColumns.POINT_COUNT} = ?, ${SessionColumns.MAX_SPEED} = ?, ${SessionColumns.ASCENT} = ? " +
            "WHERE ${SessionColumns.ID} = ?"

    val FINISH_SESSION: String =
        "UPDATE $TABLE_SESSION SET ${SessionColumns.STATUS} = ?, ${SessionColumns.ENDED_AT} = ?, " +
            "${SessionColumns.DISTANCE} = ?, ${SessionColumns.DURATION} = ?, ${SessionColumns.POINT_COUNT} = ?, " +
            "${SessionColumns.MAX_SPEED} = ?, ${SessionColumns.ASCENT} = ? WHERE ${SessionColumns.ID} = ?"

    /**
     * 把已定稿的会话改回“记录中”（用户 2026-12-06 要求的续记）。
     *
     * `ended_at` 必须清空：留着它，这条会话在库里同时是“已完成”和“在写”，
     * 列表与未结束会话扫描会各按一半理解。
     */
    val REOPEN_SESSION: String =
        "UPDATE $TABLE_SESSION SET ${SessionColumns.STATUS} = ?, ${SessionColumns.ENDED_AT} = NULL " +
            "WHERE ${SessionColumns.ID} = ?"

    val ATTACH_GPX: String =
        "UPDATE $TABLE_SESSION SET ${SessionColumns.GPX_FILE} = ?, ${SessionColumns.GPX_WRITTEN_AT} = ? " +
            "WHERE ${SessionColumns.ID} = ?"

    /** 点数不足、残留 GPX 被删掉时同步清列，避免库里写着“有文件”而磁盘上没有。 */
    val CLEAR_GPX: String =
        "UPDATE $TABLE_SESSION SET ${SessionColumns.GPX_FILE} = NULL, " +
            "${SessionColumns.GPX_WRITTEN_AT} = NULL WHERE ${SessionColumns.ID} = ?"

    /** 软删：只置位，`track_point` 的行一律保留（用户要的是“删得掉但不真丢”）。 */
    val SOFT_DELETE: String =
        "UPDATE $TABLE_SESSION SET ${SessionColumns.DELETED_AT} = ? WHERE ${SessionColumns.ID} = ?"

    val SELECT_BY_ID: String =
        "SELECT ${SessionColumns.ALL.joinToString(", ")} FROM $TABLE_SESSION WHERE ${SessionColumns.ID} = ?"

    val SELECT_LIST: String =
        "SELECT ${SessionColumns.ALL.joinToString(", ")} FROM $TABLE_SESSION " +
            "WHERE ${SessionColumns.DELETED_AT} IS NULL ORDER BY ${SessionColumns.STARTED_AT} DESC"

    val SELECT_UNFINISHED: String =
        "SELECT ${SessionColumns.ALL.joinToString(", ")} FROM $TABLE_SESSION " +
            "WHERE ${SessionColumns.STATUS} = 'RECORDING' AND ${SessionColumns.DELETED_AT} IS NULL " +
            "ORDER BY ${SessionColumns.STARTED_AT} DESC LIMIT 1"

    val SELECT_POINTS: String =
        "SELECT ${PointColumns.ALL.joinToString(", ")} FROM $TABLE_POINT " +
            "WHERE ${PointColumns.SESSION_ID} = ? ORDER BY ${PointColumns.SEQ}"

    val SELECT_POINT_COUNT: String =
        "SELECT COUNT(*) FROM $TABLE_POINT WHERE ${PointColumns.SESSION_ID} = ?"

    /** 库里所有会话名，用于“同一秒两次开始”时去重加后缀。 */
    val SELECT_NAMES: String = "SELECT ${SessionColumns.NAME} FROM $TABLE_SESSION"

    fun millis(instant: Instant): Long = instant.toEpochMilli()

    fun instant(millis: Long): Instant = Instant.ofEpochMilli(millis)

    /** 状态值：与枚举同名，读的时候也按这个名字解析。 */
    fun statusValue(recording: Boolean): String = if (recording) "RECORDING" else "COMPLETED"
}

