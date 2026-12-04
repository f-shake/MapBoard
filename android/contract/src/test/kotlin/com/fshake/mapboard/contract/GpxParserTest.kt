package com.fshake.mapboard.contract

import com.fshake.mapboard.contract.gpx.GpxErrorCode
import com.fshake.mapboard.contract.gpx.GpxParseException
import com.fshake.mapboard.contract.gpx.GpxParser
import com.fshake.mapboard.contract.gpx.GpxWarning
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** GPX DOM 只读解析的用例（对齐计划 §2.8 与 §7.4）。 */
class GpxParserTest {

    private fun parse(text: String) = GpxParser.parse(text)

    /** 把一个 trkpt 片段包进最小 gpx 外壳。 */
    private fun wrap(vararg points: String): String = """
        <?xml version="1.0" encoding="utf-8"?>
        <gpx version="1.1" creator="地图画板">
          <trk><trkseg>${points.joinToString("")}</trkseg></trk>
        </gpx>
    """.trimIndent()

    @Test
    fun parsesTrackWithSegmentsAndPoints() {
        val document = parse(ContractTestFixtures.gpxSample())
        assertEquals("1.1", document.version)
        assertEquals("地图画板", document.creator)
        assertNotNull(document.metadata)
        assertEquals(16912.33, document.metadata!!.distance!!, 0.0)
        assertEquals(java.time.Duration.ofSeconds(1498, 42_000_000), document.metadata.duration)
        assertEquals(1, document.tracks.size)
        assertEquals("测试轨迹", document.tracks.single().name)
        assertEquals(2, document.tracks.single().segments.size)
        val points = document.tracks.single().segments.flatMap { it.points }
        assertEquals(3, points.size)
        assertEquals(29.89434757, points[0].latitude, 1e-8)
        assertEquals(121.54747909, points[0].longitude, 1e-8)
        assertEquals(72.61138916015625, points[0].elevation!!, 1e-8)
        assertEquals(29.89434759, points[2].latitude, 1e-8)
        assertEquals(121.54747911, points[2].longitude, 1e-8)

        // 标准 GPX 1.1 会带默认命名空间；必须按本地名匹配（§8-25）。
        val withNamespace = ContractTestFixtures.gpxSample()
            .replace("<gpx ", "<gpx xmlns=\"http://www.topografix.com/GPX/1/1\" ")
        val namespaced = parse(withNamespace)
        assertEquals(1, namespaced.tracks.size)
        assertEquals(3, namespaced.tracks.single().segments.flatMap { it.points }.size)
    }

    @Test
    fun extensionXmlIsPreservedVerbatim() {
        val document = parse(ContractTestFixtures.gpxSample())
        val extensions = document.tracks.single().segments[0].points[0].extensionsXml
        assertNotNull(extensions)
        assertTrue(extensions!!.contains("<Accuracy>"))
        assertTrue(extensions.contains("<Speed>"))
        assertTrue(!extensions.contains("<extensions>"), "不该嵌套 <extensions>：$extensions")
        assertTrue(extensions.contains("11.267751693725586"))
    }

    @Test
    fun prefixedExtensionCarriesRootNamespaceDeclaration() {
        val text = """
            <?xml version="1.0" encoding="utf-8"?>
            <gpx version="1.1" creator="地图画板"
                 xmlns="http://www.topografix.com/GPX/1/1"
                 xmlns:gpxtpx="http://www.garmin.com/xmlschemas/TrackPointExtension/v1">
              <trk><trkseg>
                <trkpt lat="1.0" lon="2.0">
                  <extensions><gpxtpx:TrackPointExtension><gpxtpx:hr>120</gpxtpx:hr></gpxtpx:TrackPointExtension></extensions>
                </trkpt>
              </trkseg></trk>
            </gpx>
        """.trimIndent()

        val extensions = parse(text).tracks.single().segments.single().points.single().extensionsXml
        assertNotNull(extensions)
        assertTrue(
            extensions!!.contains("xmlns:gpxtpx=\"http://www.garmin.com/xmlschemas/TrackPointExtension/v1\""),
            "片段缺少前缀声明，写回新文档后前缀会未绑定：$extensions",
        )
        assertTrue(extensions.contains("<gpxtpx:hr>120</gpxtpx:hr>"), extensions)
    }

    @Test
    fun pointWithoutCoordinateIsRejected() {
        val text = wrap("""<trkpt lon="121.5"><ele>1.0</ele></trkpt>""")
        val error = assertThrows(GpxParseException::class.java) { parse(text) }
        assertEquals(GpxErrorCode.POINT_MISSING_COORDINATE, error.code)
        assertTrue(error.message.orEmpty().contains("第 1 个点"))
    }

    @Test
    fun rootNotGpxIsRejected() {
        val error = assertThrows(GpxParseException::class.java) { parse("<kml/>") }
        assertEquals(GpxErrorCode.ROOT_NOT_GPX, error.code)
        assertTrue(error.message.orEmpty().contains("kml"))
    }

    @Test
    fun invalidXmlIsRejected() {
        val error = assertThrows(GpxParseException::class.java) { parse("<gpx") }
        assertEquals(GpxErrorCode.NOT_XML, error.code)
    }

    @Test
    fun literalZIsParsedAsUtc() {
        val document = parse(ContractTestFixtures.gpxSample())
        val point = document.tracks.single().segments[0].points[0]
        assertEquals(Instant.parse("2026-06-01T06:35:48.958Z"), point.time)
        assertEquals(Instant.parse("2026-06-01T06:35:48.544Z"), document.metadata!!.time)
    }

    @Test
    fun duplicateChildKeepsFirstWithWarning() {
        val text = wrap("""<trkpt lat="1.0" lon="2.0"><ele>10.0</ele><ele>20.0</ele></trkpt>""")
        val document = parse(text)
        val point = document.tracks.single().segments.single().points.single()
        assertEquals(10.0, point.elevation!!, 0.0)
        val duplicates = document.warnings.filterIsInstance<GpxWarning.DuplicateChild>()
        assertEquals(1, duplicates.size)
        assertTrue(duplicates.single().path.contains("ele"))
    }

    @Test
    fun wptAndRteAreIgnored() {
        val text = """
            <?xml version="1.0" encoding="utf-8"?>
            <gpx version="1.1" creator="地图画板">
              <wpt lat="1.0" lon="2.0"><name>航点</name></wpt>
              <rte><rtept lat="3.0" lon="4.0"/></rte>
              <trk><trkseg>
                <trkpt lat="1.0" lon="2.0"><ele>3.0</ele></trkpt>
              </trkseg></trk>
            </gpx>
        """.trimIndent()
        val document = parse(text)
        assertEquals(1, document.tracks.size)
        assertEquals(1, document.tracks.single().segments.single().points.size)
    }

    @Test
    fun commaDecimalFallback() {
        val text = wrap("""<trkpt lat="1.0" lon="2.0"><ele>1,82</ele></trkpt>""")
        val point = parse(text).tracks.single().segments.single().points.single()
        assertEquals(1.82, point.elevation!!, 0.0)

        // 捎带守住“真的不是数字才报 INVALID_NUMBER”。
        val bad = wrap("""<trkpt lat="abc" lon="2.0"/>""")
        val error = assertThrows(GpxParseException::class.java) { parse(bad) }
        assertEquals(GpxErrorCode.INVALID_NUMBER, error.code)
    }
}
