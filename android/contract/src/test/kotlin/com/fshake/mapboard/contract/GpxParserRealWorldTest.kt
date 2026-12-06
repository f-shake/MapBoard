package com.fshake.mapboard.contract.gpx

import java.time.Duration
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 真实记录样本的解析回归（D12）。
 *
 * 夹具取自一次真实记录（坐标按约 300 米整体平移脱敏，时序、7 分钟断档、`NaN` 高程、
 * 忽大忽小的精度都保持原样）。合成数据容易只覆盖“理想情况”，而这三个坑都是现场数据里
 * 真会出现的：高程写成 `NaN`、精度从 5 米跳到 41 米、断档后段必须另起 `<trkseg>`。
 */
class GpxParserRealWorldTest {

    private fun parseFixture(): GpxDocument {
        val stream = requireNotNull(javaClass.getResourceAsStream("/gpx/real-world-20261206.gpx")) {
            "缺少夹具 /gpx/real-world-20261206.gpx"
        }
        return GpxParser.parse(stream)
    }

    @Test
    fun `fixture keeps both segments and all points`() {
        val document = parseFixture()

        assertEquals("1.1", document.version)
        assertEquals(1, document.tracks.size)
        val segments = document.tracks.single().segments
        assertEquals(2, segments.size, "7 分钟断档必须保留成两段")
        assertEquals(12, segments[0].points.size)
        assertEquals(8, segments[1].points.size)
        assertTrue(segments.all { segment -> segment.points.all { it.time != null } })
    }

    @Test
    fun `metadata distance and duration come from extensions`() {
        val metadata = parseFixture().metadata
        assertNotNull(metadata)
        assertEquals(1842.6, metadata!!.distance!!, 1e-9)
        assertEquals(Duration.ofMinutes(12).plusSeconds(41), metadata.duration)
        assertEquals(Instant.parse("2026-12-06T01:17:00Z"), metadata.time)
    }

    @Test
    fun `nan elevation is a warning not a crash`() {
        val document = parseFixture()
        val nanPoint = document.tracks.single().segments[0].points[4]

        assertEquals(null, nanPoint.elevation, "NaN 高程应被丢弃")
        assertTrue(
            document.warnings.any { it is GpxWarning.InvalidValue },
            "应留下无效值的告警，而不是静默通过",
        )
    }

    @Test
    fun `point extensions are preserved verbatim`() {
        val document = parseFixture()
        val first = document.tracks.single().segments[0].points.first()

        assertNotNull(first.extensionsXml)
        assertTrue(first.extensionsXml!!.contains("accuracy"))
        assertTrue(first.extensionsXml!!.contains("speed"))
    }
}

