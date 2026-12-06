package com.fshake.mapboard.data.track

import com.fshake.mapboard.contract.gpx.GpxParser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 点级 `<extensions>` 的解析（A7.3 第 4 条）。
 *
 * 背景：这些标签是我们自己导出时写出去的（`GpxFileWriter`），导入时此前一律写死 null，
 * 于是导入的轨迹在气泡里“速度、精度”永远显示横线，而着色却用位移补算速度——同一条线，
 * 卡片说没有速度、颜色却在表示速度。
 */
class GpxPointExtensionsTest {

    @Test
    fun `reads the tags our own exporter writes`() {
        val xml = "<accuracy>8.6</accuracy><verticalAccuracy>12.2</verticalAccuracy>" +
            "<speed>1.1</speed><pressure>1006.72</pressure><pressureDelta>0.0</pressureDelta>"

        val parsed = GpxPointExtensions.parse(xml)

        assertEquals(8.6f, parsed.accuracyMeters)
        assertEquals(12.2f, parsed.verticalAccuracyMeters)
        assertEquals(1.1, parsed.speedMps)
        assertEquals(1006.72, parsed.pressureHpa)
        assertEquals(0.0, parsed.pressureDeltaMeters)
    }

    @Test
    fun `tolerates namespace prefixes from other recorders`() {
        // 外部 App 常写成 <gpxtpx:speed>，只按标签名取值才不会漏
        val parsed = GpxPointExtensions.parse("<gpxtpx:speed>3.5</gpxtpx:speed>")

        assertEquals(3.5, parsed.speedMps)
        assertNull(parsed.accuracyMeters, "没写精度时不能凭空给个 0")
    }

    @Test
    fun `missing or empty extensions yield nothing instead of zero`() {
        assertTrue(GpxPointExtensions.parse(null).isEmpty, "null 应表示“没有任何附加信息”")
        assertTrue(GpxPointExtensions.parse("").isEmpty)
        assertTrue(GpxPointExtensions.parse("   ").isEmpty)
        // 空标签：有标签但没有值，与缺失同样处理（0 是有意义的值，不能拿它冒充“不知道”）
        assertTrue(GpxPointExtensions.parse("<accuracy></accuracy>").isEmpty)
    }

    @Test
    fun `non numeric values are ignored`() {
        val parsed = GpxPointExtensions.parse("<speed>not-a-number</speed><accuracy>NaN</accuracy>")

        assertNull(parsed.speedMps)
        assertNull(parsed.accuracyMeters)
    }

    @Test
    fun `reads extensions after the real parser injected xmlns into the fragment`() {
        // 回归守卫：GpxParser 是 isNamespaceAware = false，会把根上的 xmlns 当属性收集、
        // 再补写到每个扩展子元素，片段于是长成 `<accuracy xmlns="...">6.0</accuracy>`。
        // 只喂裸字符串给 parse() 绕过了这条链，测不出“标准 GPX 一条都读不到”的问题。
        val gpx = """
            <?xml version="1.0" encoding="UTF-8"?>
            <gpx version="1.1" creator="other" xmlns="http://www.topografix.com/GPX/1/1">
              <trk><trkseg><trkpt lat="30.0" lon="120.0">
                <ele>8.0</ele><time>2026-12-06T06:36:44Z</time>
                <extensions><accuracy>6.0</accuracy><speed>2.5</speed></extensions>
              </trkpt></trkseg></trk>
            </gpx>
        """.trimIndent()
        val point = GpxParser.parse(gpx.byteInputStream())
            .tracks.first().segments.first().points.first()
        val xml = point.extensionsXml.orEmpty()
        assertTrue(xml.contains("xmlns"), "夹具必须真的带上被注入的 xmlns，否则这条守卫是空的：$xml")

        val parsed = GpxPointExtensions.parse(xml)

        assertEquals(6.0f, parsed.accuracyMeters)
        assertEquals(2.5, parsed.speedMps)
    }

    @Test
    fun `unknown tags do not break the known ones`() {
        val parsed = GpxPointExtensions.parse("<foo>1</foo><speed>2.0</speed><bar>x</bar>")

        assertEquals(2.0, parsed.speedMps)
        assertEquals(false, parsed.isEmpty)
    }
}
