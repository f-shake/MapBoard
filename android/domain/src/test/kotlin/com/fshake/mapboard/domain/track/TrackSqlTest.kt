package com.fshake.mapboard.domain.track

import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * SQL 文本：建表与插入的列必须对得上，软删谓词与排序不能漏。
 *
 * 真实 SQLite 只能在设备上跑（本仓库没有 Robolectric/instrumentation），
 * 这里守的是最容易写错、又最容易被设备端测试漏掉的那些字符串。
 */
class TrackSqlTest {

    private val createSession = TrackSql.CREATE_STATEMENTS.first { it.contains(TrackSql.TABLE_SESSION) }
    private val createPoint = TrackSql.CREATE_STATEMENTS.first { it.contains(TrackSql.TABLE_POINT) }

    @Test
    fun createStatementsCoverBothTablesAndIndex() {
        assertEquals(3, TrackSql.CREATE_STATEMENTS.size)
        assertTrue(TrackSql.CREATE_STATEMENTS.any { it.contains("idx_session_started") })
    }

    @Test
    fun everySessionColumnExistsInCreateStatement() {
        TrackSql.SessionColumns.ALL.forEach { column ->
            assertTrue(createSession.contains(column), "建表语句缺少列 $column")
        }
    }

    @Test
    fun everyPointColumnExistsInCreateStatementAndInsert() {
        TrackSql.PointColumns.ALL.forEach { column ->
            assertTrue(createPoint.contains(column), "点表建表语句缺少列 $column")
            assertTrue(TrackSql.INSERT_POINT.contains(column), "插入语句缺少列 $column")
        }
    }

    @Test
    fun listQueryHidesSoftDeletedRowsAndSortsNewestFirst() {
        assertTrue(TrackSql.SELECT_LIST.contains("${TrackSql.SessionColumns.DELETED_AT} IS NULL"))
        assertTrue(TrackSql.SELECT_LIST.contains("ORDER BY ${TrackSql.SessionColumns.STARTED_AT} DESC"))
    }

    @Test
    fun unfinishedQueryOnlyLooksAtRecordingSessions() {
        assertTrue(TrackSql.SELECT_UNFINISHED.contains("'RECORDING'"))
        assertTrue(TrackSql.SELECT_UNFINISHED.contains("LIMIT 1"))
    }

    @Test
    fun softDeleteOnlySetsDeletedAt() {
        assertTrue(TrackSql.SOFT_DELETE.startsWith("UPDATE ${TrackSql.TABLE_SESSION} SET"))
        assertTrue(TrackSql.SOFT_DELETE.contains("${TrackSql.SessionColumns.DELETED_AT} = ?"))
        assertTrue(!TrackSql.SOFT_DELETE.contains("DELETE FROM"))
    }

    @Test
    fun attachGpxWritesFileAndTimestamp() {
        assertTrue(TrackSql.ATTACH_GPX.contains(TrackSql.SessionColumns.GPX_FILE))
        assertTrue(TrackSql.ATTACH_GPX.contains(TrackSql.SessionColumns.GPX_WRITTEN_AT))
    }

    @Test
    fun millisRoundTripKeepsInstant() {
        val instant = Instant.parse("2026-12-05T06:30:12.123Z")

        assertEquals(instant, TrackSql.instant(TrackSql.millis(instant)))
    }

    @Test
    fun dropStatementsRemovePointTableBeforeSessionTable() {
        assertEquals(2, TrackSql.DROP_STATEMENTS.size)
        assertTrue(TrackSql.DROP_STATEMENTS.first().contains(TrackSql.TABLE_POINT))
        assertTrue(TrackSql.DROP_STATEMENTS.last().contains(TrackSql.TABLE_SESSION))
    }

    @Test
    fun pragmasRequestWalAndNormalSync() {
        assertTrue(TrackSql.PRAGMAS.any { it.contains("journal_mode=WAL") })
        assertTrue(TrackSql.PRAGMAS.any { it.contains("synchronous=NORMAL") })
    }

    @Test
    fun statusValuesMatchEnumNames() {
        assertEquals("RECORDING", TrackSql.statusValue(recording = true))
        assertEquals("COMPLETED", TrackSql.statusValue(recording = false))
    }

    // ---- v3 增量升级 ----

    @Test
    fun databaseVersionIsThree() {
        assertEquals(3, TrackSql.DATABASE_VERSION)
    }

    @Test
    fun upgradeFromV2AddsThreeNullableColumns() {
        assertEquals(3, TrackSql.UPGRADE_V2_TO_V3.size)
        listOf(
            TrackSql.PointColumns.VERTICAL_ACCURACY,
            TrackSql.PointColumns.PRESSURE_HPA,
            TrackSql.PointColumns.PRESSURE_DELTA,
        ).forEach { column ->
            assertTrue(
                TrackSql.UPGRADE_V2_TO_V3.any { it.contains("ADD COLUMN $column") },
                "v2→v3 缺少列 $column 的 ALTER",
            )
        }
    }

    @Test
    fun upgradeNeverDropsOrRebuildsTables() {
        TrackSql.UPGRADE_V2_TO_V3.forEach { statement ->
            assertTrue(!statement.contains("DROP", ignoreCase = true), "升级不能删表：历史轨迹会全丢")
            assertTrue(!statement.contains("CREATE TABLE", ignoreCase = true))
        }
    }

    @Test
    fun insertPointHasOnePlaceholderPerColumn() {
        assertEquals(
            TrackSql.PointColumns.ALL.size,
            Regex("\\?").findAll(TrackSql.INSERT_POINT).count(),
            "插入语句的占位符数量必须与列数一致（绑定顺序按 PointColumns.ALL）",
        )
    }
}
