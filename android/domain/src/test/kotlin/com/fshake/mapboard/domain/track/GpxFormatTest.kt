package com.fshake.mapboard.domain.track

import com.fshake.mapboard.domain.model.TrackPoint
import com.fshake.mapboard.domain.model.TrackStats
import java.time.Instant
import java.util.Locale
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * GPX 模板：结构、UTC 时间戳、数字格式与唯一收尾标签。
 */
class GpxFormatTest {

    private val startedAt = Instant.parse("2026-12-05T06:30:12Z")

    private fun point(
        longitude: Double = 121.5501234,
        latitude: Double = 29.8712345,
        altitude: Double? = 12.3,
        time: Instant = Instant.parse("2026-12-05T06:30:14Z"),
        accuracy: Float? = 5f,
        speed: Double? = 1.5,
        pressure: Double? = null,
        pressureDelta: Double? = null,
    ) = TrackPoint(
        seq = 1,
        latitude = latitude,
        longitude = longitude,
        altitudeMeters = altitude,
        accuracyMeters = accuracy,
        speedMps = speed,
        timeUtc = time,
        pressureHpa = pressure,
        pressureDeltaMeters = pressureDelta,
    )

    private val stats = TrackStats(
        pointCount = 756,
        distanceMeters = 1523.44,
        durationMillis = 1_512_000L,
        currentSpeedMps = 1.2,
        maxSpeedMps = 3.4,
        avgSpeedMps = 1.0,
        ascentMeters = 12.0,
        lastAccuracyMeters = 5f,
    )

    @Test
    fun headerCarriesVersionCreatorAndOpenSegment() {
        val text = GpxFormat.header("20261205-143012", startedAt, stats)

        assertTrue(text.startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?>"))
        assertTrue(text.contains("<gpx version=\"1.1\" creator=\"地图画板\">"))
        assertTrue(text.contains("<name>20261205-143012</name>"))
        assertTrue(text.endsWith("<trkseg>\n"))
    }

    @Test
    fun statisticsGoIntoMetadataExtensionsBeforeAnyTrackSegment() {
        // GPX 1.1 的 trkType 里 <extensions> 必须排在 <trkseg> 之前，而本仓库的解析器
        // （:contract 的 GpxParser 与桌面端 GpxSerializer）只从 metadata/extensions 读，
        // 所以统计只能写在 metadata 里；写在 trk 里等于写了一份没人能读的装饰。
        val text = GpxFormat.document("20261205-143012", startedAt, listOf(point(), point()), stats)

        val metadata = text.substringBefore("</metadata>")
        assertTrue(metadata.contains("<distance>1523.4</distance>"))
        assertTrue(metadata.contains("<duration>00:25:12</duration>"))
        assertTrue(metadata.contains("<points>756</points>"))
        assertTrue(
            text.indexOf("</metadata>") < text.indexOf("<trk>"),
            "metadata 必须先于 trk 结束，统计才有合法位置",
        )
    }

    @Test
    fun pointTimeIsUtcWithMillisAndZuluSuffix() {
        val text = GpxFormat.pointLine(point(time = Instant.parse("2026-12-05T06:30:14Z")))

        assertTrue(text.contains("<time>2026-12-05T06:30:14.000Z</time>"))
    }

    @Test
    fun pointWritesLongitudeBeforeLatitude() {
        val text = GpxFormat.pointLine(point())

        assertTrue(text.indexOf("lon=") < text.indexOf("lat="))
        assertTrue(text.contains("lon=\"121.5501234\""))
        assertTrue(text.contains("lat=\"29.8712345\""))
    }

    @Test
    fun pointKeepsDotDecimalEvenUnderGermanLocale() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            val text = GpxFormat.pointLine(point())

            assertTrue(text.contains("\"121.5501234\""), "德语区域下仍必须是点号小数")
            assertTrue(text.contains("<ele>12.3</ele>"))
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun pointOmitsElevationWhenAltitudeIsUnknown() {
        val text = GpxFormat.pointLine(point(altitude = null))

        assertTrue(!text.contains("<ele>"))
    }

    @Test
    fun footerClosesTrackAndDocument() {
        val text = GpxFormat.footer()

        assertTrue(text.contains("</trkseg>"))
        assertTrue(text.contains("</trk>"))
        assertTrue(text.endsWith("</gpx>\n"))
        assertTrue(!text.contains("<extensions>"), "统计已经写在 metadata 里，收尾不该再写一份")
    }

    @Test
    fun documentClosesGpxExactlyOnce() {
        val text = GpxFormat.document("20261205-143012", startedAt, listOf(point(), point()), stats)

        assertEquals(1, Regex("</gpx>").findAll(text).count())
        assertEquals(2, Regex("<trkpt ").findAll(text).count())
    }

    @Test
    fun formatDurationKeepsCountingPastOneDay() {
        assertEquals("25:00:00", GpxFormat.formatDuration(25 * 3600 * 1000L))
        assertEquals("00:00:05", GpxFormat.formatDuration(5_000L))
        assertEquals("00:00:00", GpxFormat.formatDuration(-1L))
    }

    @Test
    fun nameIsEscaped() {
        val text = GpxFormat.header("a&b<c>", startedAt, stats)

        assertTrue(text.contains("<name>a&amp;b&lt;c&gt;</name>"))
    }

    // ---- 点级 <extensions> ----

    @Test
    fun pointWritesSingleLayerExtensionsInFixedOrder() {
        val text = GpxFormat.pointLine(point(pressure = 1013.25, pressureDelta = -1.5))

        assertEquals(1, Regex("<extensions>").findAll(text).count(), "只能有一层 extensions")
        assertEquals(1, Regex("</extensions>").findAll(text).count())
        assertTrue(
            text.indexOf("<accuracy>") < text.indexOf("<vspeed>") &&
                text.indexOf("<vspeed>") < text.indexOf("<pressure>") &&
                text.indexOf("<pressure>") < text.indexOf("<pressureDelta>"),
            "扩展项顺序固定，回读与对账才可比",
        )
        assertTrue(text.contains("<accuracy>5.0</accuracy>"))
        assertTrue(text.contains("<vspeed>1.5</vspeed>"))
        assertTrue(text.contains("<pressure>1013.25</pressure>"))
        assertTrue(text.contains("<pressureDelta>-1.5</pressureDelta>"))
    }

    @Test
    fun extensionsOnlyCarryValuesThatExist() {
        val text = GpxFormat.pointLine(point(accuracy = null, speed = null, pressure = 1002.0))

        assertTrue(!text.contains("<accuracy>"))
        assertTrue(!text.contains("<vspeed>"))
        assertTrue(text.contains("<pressure>1002.00</pressure>"))
        assertTrue(!text.contains("<pressureDelta>"))
    }

    @Test
    fun extensionsAreOmittedWhenNothingToWrite() {
        val text = GpxFormat.pointLine(
            point(accuracy = null, speed = null, pressure = null, pressureDelta = null),
        )

        assertTrue(!text.contains("<extensions>"), "四项全空时不写空元素")
    }

    @Test
    fun extensionsKeepDotDecimalUnderGermanLocale() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            val text = GpxFormat.pointLine(point(pressure = 1013.25, pressureDelta = -1.5))

            assertTrue(text.contains("<pressure>1013.25</pressure>"), "气压是两位小数、点号")
            assertTrue(text.contains("<pressureDelta>-1.5</pressureDelta>"))
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun extensionsAreIndentedOneLevelDeeperThanTime() {
        val text = GpxFormat.pointLine(point(pressure = 1013.25))

        assertTrue(text.contains("\t\t\t\t<extensions>\n"), "extensions 与 <time> 同级")
        assertTrue(text.contains("\t\t\t\t\t<pressure>"), "扩展项再缩进一级")
        assertTrue(text.contains("\t\t\t\t</extensions>\n"))
    }
}
