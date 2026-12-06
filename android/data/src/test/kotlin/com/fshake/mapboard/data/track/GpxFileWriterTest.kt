package com.fshake.mapboard.data.track

import com.fshake.mapboard.contract.gpx.GpxParser
import com.fshake.mapboard.domain.AppDispatchers
import com.fshake.mapboard.domain.model.TrackPoint
import com.fshake.mapboard.domain.model.TrackSession
import com.fshake.mapboard.domain.model.TrackStats
import com.fshake.mapboard.domain.model.TrackStatus
import com.fshake.mapboard.domain.track.TrackStatsAccumulator
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/**
 * GPX 写出的纯 JVM 单测。
 *
 * 回读用 `:contract` 的 [GpxParser]，而不是比对字符串：字符串比对只能证明“和我写的一样”，
 * 解析器能证明“桌面端/契约侧真的读得进去”。测试跑在临时目录，不碰应用私有目录。
 */
class GpxFileWriterTest {

    @TempDir
    lateinit var filesDir: File

    private lateinit var paths: TrackPaths
    private lateinit var writer: GpxFileWriter

    private val dispatchers = AppDispatchers(
        io = Dispatchers.Unconfined,
        default = Dispatchers.Unconfined,
        main = Dispatchers.Unconfined,
    )

    @BeforeEach
    fun setUp() {
        paths = TrackPaths(filesDir)
        writer = GpxFileWriter(paths, dispatchers)
    }

    @Test
    fun writesGpxThatContractParserCanRead() = runBlocking {
        val points = threePoints()
        val stats = statsOf(points)

        val file = writer.write(session(), points, stats)

        assertTrue(file.isFile, "写出后应存在 GPX 文件")
        val document = GpxParser.parse(file)
        assertEquals("1.1", document.version, "版本应与契约侧保持一致")
        assertEquals(session().name, document.metadata?.name, "metadata 名称为会话名")
        assertEquals(points.size, document.tracks.single().segments.single().points.size)
    }

    @Test
    fun keepsCoordinatesAndTimesInWriteOrder() = runBlocking {
        val points = threePoints()

        val parsed = GpxParser.parse(writer.write(session(), points, statsOf(points)))
            .tracks.single().segments.single().points

        // 坐标按 7 位小数写出，回读误差应在 1e-9 以内；顺序必须与传入一致
        points.forEachIndexed { index, expected ->
            assertEquals(expected.latitude, parsed[index].latitude, 1e-9, "第 $index 个点纬度不一致")
            assertEquals(expected.longitude, parsed[index].longitude, 1e-9, "第 $index 个点经度不一致")
            assertEquals(expected.timeUtc, parsed[index].time, "第 $index 个点时间不一致")
        }
        assertEquals(points.first().timeUtc, parsed.first().time, "首点时间应原样保留")
        assertEquals(points.first().altitudeMeters, parsed.first().elevation, "海拔应原样保留")
    }

    @Test
    fun closesGpxElementExactlyOnce() = runBlocking {
        val points = threePoints()

        val text = writer.write(session(), points, statsOf(points)).readText()

        assertEquals(1, text.split("</gpx>").size - 1, "根元素只能关闭一次，否则尾部会被拼两遍")
    }

    @Test
    fun leavesNoTemporaryFileBehind() = runBlocking {
        val points = threePoints()

        writer.write(session(), points, statsOf(points))

        // 必须扫目录：TrackPaths.temporaryFile 每次都生成一个新名字（带 nanoTime），
        // 拿它去 exists() 永远为假，等于什么都没断言。
        assertTrue(temporaryFiles().isEmpty(), "成功写出后不应残留临时文件，实际 ${temporaryFiles().map { it.name }}")
    }

    @Test
    fun cleansStaleTemporaryFileFromPreviousRunBeforeWriting() = runBlocking {
        paths.ensureTracksDir()
        val stale = paths.temporaryFile(session().name).also { it.writeText("上次写到一半") }
        assertTrue(stale.isFile, "准备一个残留的临时文件")

        writer.write(session(), threePoints(), statsOf(threePoints()))

        assertFalse(stale.exists(), "开写前应清掉同一条会话的残留临时文件")
    }

    @Test
    fun writesToStreamWithoutTouchingTracksDirectory() = runBlocking {
        val points = threePoints()

        val sink = ByteArrayOutputStream()
        writer.writeTo(sink, session(), points, statsOf(points))

        // 导出必须只写流：落一份“定稿文件名”的私有文件会让后续导出把半截数据当定稿复制出去
        assertTrue(
            paths.tracksDir.listFiles().isNullOrEmpty(),
            "导出不该在 tracks/ 里留下任何文件，实际 ${paths.tracksDir.listFiles()?.map { it.name }}",
        )
        val document = GpxParser.parse(sink.toByteArray().inputStream())
        assertEquals(points.size, document.tracks.single().segments.single().points.size)
    }

    @Test
    fun escapesSpecialCharactersInSessionName() = runBlocking {
        // 文件名里只放 & 与空格、单引号：尖括号和双引号在 Windows 上不能做文件名，
        // 而 & 已经足够验证 GpxFormat 的 XML 转义
        val name = "20261205-143012 & 带 空格 'quote'"
        val subject = session(name = name)
        val points = threePoints()

        val file = writer.write(subject, points, statsOf(points))

        val text = file.readText()
        assertTrue(text.contains("&amp;"), "名称里的 & 必须转义")
        assertFalse(text.contains(" & 带"), "未经转义的 & 会破坏 XML")
        assertEquals(name, GpxParser.parse(file).metadata?.name, "转义后回读应还原原名")
    }

    @Test
    fun failedWriteRemovesTemporaryFile() {
        val name = "20261205-150000"
        paths.ensureTracksDir()
        // 用非空目录占住目标名：删不掉也改不了名，模拟“目标不可覆盖”的真实失败
        val blocker = paths.gpxFile(name)
        assertTrue(blocker.mkdirs(), "准备目标占位目录")
        File(blocker, "keep.txt").writeText("x")

        // 至少两个点才进得了写入路径（少于两个点是另一道闸，见上面那条用例）
        val twoPoints = listOf(
            point(1, 29.8, 121.5, START),
            point(2, 29.8005, 121.5005, START.plusSeconds(5)),
        )
        assertThrows(IOException::class.java) {
            runBlocking { writer.write(session(name = name), twoPoints, statsOf(twoPoints)) }
        }
        assertTrue(temporaryFiles().isEmpty(), "失败后不能留下临时文件，实际 ${temporaryFiles().map { it.name }}")
        assertNotNull(blocker.listFiles()?.firstOrNull(), "占位目录里的内容不应被误删")
    }

    /** 目录里残留的临时文件（不能拿 temporaryFile() 的新名字去判断，那永远不存在）。 */
    private fun temporaryFiles(): List<File> =
        paths.tracksDir.listFiles { file -> file.name.endsWith(TrackPaths.TEMPORARY_SUFFIX) }
            ?.toList()
            .orEmpty()

    private fun session(name: String = "20261205-143012"): TrackSession = TrackSession(
        id = 1L,
        name = name,
        startedAtUtc = START,
        endedAtUtc = null,
        status = TrackStatus.RECORDING,
        stats = TrackStats.Empty,
        gpxFile = null,
    )

    private fun threePoints(): List<TrackPoint> = listOf(
        point(1, 30.1234567, 120.7654321, START.plusSeconds(1)),
        point(2, 30.1235567, 120.7654321, START.plusSeconds(3)),
        point(3, 30.1236567, 120.7654321, START.plusSeconds(5)),
    )

    @Test
    fun `fewer than two points never writes a file`() = runBlocking {
        // 用户 2026-12-06 反馈：0 个点或 1 个点也生成了 GPX。
        // 这里守的是最后一道闸：写文件这一层就不接受少于两个点。
        val session = session()
        val onePoint = listOf(point(1, 29.8, 121.5, START))

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { writer.write(session, onePoint, statsOf(onePoint)) }
        }
        assertFalse(paths.gpxFile(session.name).exists(), "不该留下空 GPX")
    }

    private fun point(seq: Int, latitude: Double, longitude: Double, timeUtc: Instant): TrackPoint =
        TrackPoint(
            seq = seq,
            latitude = latitude,
            longitude = longitude,
            altitudeMeters = 12.5,
            accuracyMeters = 5f,
            speedMps = 1.2,
            timeUtc = timeUtc,
        )

    private fun statsOf(points: List<TrackPoint>): TrackStats {
        val accumulator = TrackStatsAccumulator(START)
        var stats = TrackStats.Empty
        points.forEach { stats = accumulator.add(it) }
        return stats
    }

    private companion object {
        val START: Instant = Instant.parse("2026-12-05T06:30:12.123Z")
    }
}


