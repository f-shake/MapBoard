package com.fshake.mapboard.data.track

import com.fshake.mapboard.contract.gpx.GpxParser
import com.fshake.mapboard.domain.AppDispatchers
import com.fshake.mapboard.domain.model.TrackPoint
import com.fshake.mapboard.domain.model.TrackSession
import com.fshake.mapboard.domain.model.TrackStats
import com.fshake.mapboard.domain.model.TrackStatus
import com.fshake.mapboard.domain.track.TrackStatsAccumulator
import java.io.File
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/**
 * 写出来的 GPX 能不能被“读回去”——用 `:contract` 的 [GpxParser] 走一遍往返。
 *
 * 计划 §11.2 把这一条单独列出来，是因为它守着一个真实踩过的坑：统计曾经写在
 * `</trkseg>` 之后的 trk 级 `<extensions>` 里，位置不合 GPX 1.1，而本仓库的解析器
 * （`:contract` 的 `GpxParser` 与桌面端 `GpxSerializer`）只从 `metadata/extensions` 读
 * `distance`/`duration`——写进去的统计没有任何人能读出来。只比对字符串的用例看不出这件事。
 */
class TrackGpxRoundTripTest {

    @TempDir
    lateinit var filesDir: File

    private lateinit var paths: TrackPaths
    private lateinit var writer: GpxFileWriter

    private val startedAt = Instant.parse("2026-12-05T06:30:12.123Z")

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
    fun statisticsSurviveTheRoundTripThroughContractParser() = runBlocking {
        val points = threePoints()
        val stats = statsOf(points)
        assertTrue(stats.distanceMeters > 0.0, "用例本身要有里程，否则断言没意义")

        val parsed = GpxParser.parse(writer.write(session(), points, stats))

        assertEquals(
            stats.distanceMeters,
            parsed.metadata?.distance ?: Double.NaN,
            0.1,
            "里程必须能被解析器读回（曾经写在 trk/extensions 里，谁读不到）",
        )
        val duration = parsed.metadata?.duration
        assertNotNull(duration, "时长必须能被解析器读回")
        // GPX 里的时长是 HH:MM:SS，读回来只能到秒，所以按秒级容差比
        val durationMillis = duration?.toMillis() ?: -1L
        assertTrue(
            kotlin.math.abs(stats.durationMillis - durationMillis) <= 2_000,
            "时长往返后应与统计一致：写 ${stats.durationMillis} ms，读回 $durationMillis ms",
        )
    }

    @Test
    fun pointsKeepOrderAndCoordinates() = runBlocking {
        val points = threePoints()

        val parsed = GpxParser.parse(writer.write(session(), points, statsOf(points)))
            .tracks.single().segments.single().points

        assertEquals(points.size, parsed.size)
        points.forEachIndexed { index, expected ->
            assertEquals(expected.latitude, parsed[index].latitude, 1e-6, "第 ${index + 1} 个点纬度")
            assertEquals(expected.longitude, parsed[index].longitude, 1e-6, "第 ${index + 1} 个点经度")
        }
    }

    @Test
    fun timestampsStayUtcAfterRoundTrip() = runBlocking {
        val points = threePoints()

        val parsed = GpxParser.parse(writer.write(session(), points, statsOf(points)))
            .tracks.single().segments.single().points

        assertEquals(points.first().timeUtc, parsed.first().time, "时间戳必须是同一个时刻（UTC）")
    }

    @Test
    fun rewritingTheSameSessionOverwritesInPlace() = runBlocking {
        val points = threePoints()
        val first = writer.write(session(), points, statsOf(points))
        val second = writer.write(session(), points.take(2), statsOf(points.take(2)))

        assertEquals(first.absolutePath, second.absolutePath, "同一会话只有一份 GPX")
        val gpxFiles = paths.tracksDir.listFiles()?.filter { it.name.endsWith(".gpx") }.orEmpty()
        assertEquals(1, gpxFiles.size, "覆盖写不应留下第二份文件")
        assertEquals(
            2,
            GpxParser.parse(second).tracks.single().segments.single().points.size,
            "覆盖后的内容应是新写的那一份",
        )
    }

    @Test
    fun pointLevelExtensionsSurviveTheRoundTrip() = runBlocking {
        // 带精度 / 速度 / 气压 / 相对高差的点：写出去的 <extensions> 必须能被解析器读回。
        // 垂直精度**不在**这里面：GPX 的点级扩展没有它（只落 SQLite 的 vacc_m 列），
        // 早先这里塞了个 verticalAccuracyMeters 却没有对应断言，只会让人以为它有往返保障
        val points = threePoints().mapIndexed { index, point ->
            if (index == 0) {
                point.copy(
                    pressureHpa = 1013.25,
                    pressureDeltaMeters = -1.5,
                )
            } else {
                point
            }
        }

        val parsed = GpxParser.parse(writer.write(session(), points, statsOf(points)))
            .tracks.single().segments.single().points

        val xml = parsed.first().extensionsXml.orEmpty()
        assertTrue(xml.contains("<accuracy>5.0</accuracy>"), "水平精度应写在 extensions 里：$xml")
        assertTrue(xml.contains("<vspeed>1.4</vspeed>"), "速度应写在 extensions 里：$xml")
        assertTrue(xml.contains("<pressure>1013.25</pressure>"), "气压应两位小数：$xml")
        assertTrue(xml.contains("<pressureDelta>-1.5</pressureDelta>"), "相对高差应是带符号一位小数：$xml")
    }

    private fun session() = TrackSession(
        id = 1L,
        name = "20261205-143012",
        startedAtUtc = startedAt,
        endedAtUtc = startedAt.plusSeconds(30),
        status = TrackStatus.COMPLETED,
        stats = TrackStats.Empty,
        gpxFile = null,
    )

    private fun threePoints(): List<TrackPoint> = (1..3).map { seq ->
        TrackPoint(
            seq = seq,
            latitude = 30.2720 + seq * 0.0001,
            longitude = 120.1550 + seq * 0.0001,
            altitudeMeters = 12.0,
            accuracyMeters = 5f,
            speedMps = 1.4,
            timeUtc = startedAt.plusSeconds(seq.toLong() * 2),
        )
    }

    private fun statsOf(points: List<TrackPoint>): TrackStats {
        val accumulator = TrackStatsAccumulator(startedAt)
        var stats = TrackStats.Empty
        points.forEach { stats = accumulator.add(it) }
        return stats
    }
}
