package com.fshake.mapboard.data.track

import java.io.File
import java.time.Instant
import java.time.ZoneId
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/**
 * 轨迹路径与命名的纯 JVM 用例。
 *
 * 临时目录就当作设备的 filesDir：本类只依赖 `java.io.File` 与 `java.time`，
 * 不需要 Android 运行时，也不需要真正打开数据库。
 */
class TrackPathsTest {

    @TempDir
    lateinit var filesRoot: File

    private fun paths() = TrackPaths(filesRoot)

    @Test
    fun tracksDirIsUnderFilesRoot() {
        val paths = paths()

        assertEquals(File(filesRoot, "tracks"), paths.tracksDir)
        assertFalse(paths.tracksDir.exists(), "构造 TrackPaths 不应产生副作用")
    }

    @Test
    fun ensureTracksDirIsIdempotent() {
        val paths = paths()

        assertTrue(paths.ensureTracksDir(), "第一次建目录应成功")
        assertTrue(paths.tracksDir.isDirectory, "目录未创建")

        assertTrue(paths.ensureTracksDir(), "重复调用应仍然成功")
        assertEquals(listOf("tracks"), filesRoot.listFiles()?.map { it.name })
    }

    @Test
    fun databaseFileIsInsideTracksDir() {
        val paths = paths()

        assertEquals(File(paths.tracksDir, "tracks.db"), paths.databaseFile)
        assertEquals("tracks.db", paths.databaseFile.name)
        assertEquals(paths.tracksDir, paths.databaseFile.parentFile)
    }

    @Test
    fun gpxFilesShareNameAndUseExpectedSuffixes() {
        val paths = paths()
        val name = "20261205-143012"

        val gpx = paths.gpxFile(name)
        assertEquals(File(paths.tracksDir, "$name.gpx"), gpx)
        assertEquals(paths.tracksDir, gpx.parentFile)

        val temporary = paths.temporaryFile(name)
        assertEquals(paths.tracksDir, temporary.parentFile)
        assertTrue(temporary.name.startsWith("$name.gpx."), "临时文件名以 GPX 名开头")
        assertTrue(temporary.name.endsWith(".tmp"), "临时文件应以 .tmp 结尾")
        assertNotEquals(
            paths.temporaryFile(name),
            paths.temporaryFile(name),
            "两次的临时名必须不同：导出与停止收尾可能同时给同一条会话写文件",
        )
        assertNotEquals(gpx, temporary, "临时文件不能覆盖最终文件")
    }

    @Test
    fun newNameUsesLocalZoneNotUtc() {
        val startedAt = Instant.parse("2026-12-05T06:30:12Z")

        assertEquals(
            "20261205-143012",
            paths().newName(startedAt, ZoneId.of("Asia/Shanghai")),
        )
        // 同一个 Instant 在 UTC 下是 06:30:12，用来证明上面不是直接抄 UTC。
        assertEquals("20261205-063012", paths().newName(startedAt, ZoneId.of("UTC")))
    }

    @Test
    fun newNameDoesNotRepeatAcrossMidnight() {
        val zone = ZoneId.of("Asia/Shanghai")
        val beforeMidnight = Instant.parse("2026-12-05T15:59:59Z")
        val afterMidnight = Instant.parse("2026-12-05T16:00:00Z")

        assertEquals("20261205-235959", paths().newName(beforeMidnight, zone))
        assertEquals("20261206-000000", paths().newName(afterMidnight, zone))
        assertNotEquals(
            paths().newName(beforeMidnight, zone),
            paths().newName(afterMidnight, zone),
            "相差一秒但跨了零点，名字必须不同",
        )
    }

    @Test
    fun uniqueNameKeepsDesiredWhenFree() {
        val desired = "20261205-143012"

        assertEquals(desired, paths().uniqueName(desired, emptySet()))
        // 只有带后缀的名字存在、基名空闲时，仍应直接用基名。
        assertEquals(desired, paths().uniqueName(desired, setOf("$desired-2")))
    }

    @Test
    fun uniqueNameAppendsIncrementingSuffix() {
        val desired = "20261205-143012"

        assertEquals("$desired-2", paths().uniqueName(desired, setOf(desired)))
        assertEquals("$desired-3", paths().uniqueName(desired, setOf(desired, "$desired-2")))
        assertEquals(
            "$desired-4",
            paths().uniqueName(desired, setOf(desired, "$desired-2", "$desired-3")),
        )
    }
}
