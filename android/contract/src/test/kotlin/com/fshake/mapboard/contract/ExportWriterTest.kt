package com.fshake.mapboard.contract

import com.fshake.mapboard.contract.export.AttributeCsvWriter
import com.fshake.mapboard.contract.export.GeoJsonFeature
import com.fshake.mapboard.contract.export.GeoJsonGeometry
import com.fshake.mapboard.contract.export.GeoJsonWriter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 导出：CSV 的 Excel 兼容性与 GeoJSON 的 RFC 7946 形态。
 */
class ExportWriterTest {

    // ---- CSV ----

    @Test
    fun `csv starts with a bom so excel reads chinese`() {
        val text = AttributeCsvWriter.write(listOf("名称"), listOf(listOf("洪塘中路")))

        assertTrue(text.startsWith("\uFEFF"), "缺 BOM 时 Excel 会按本地代码页解码")
        assertTrue(text.contains("名称"))
        assertTrue(text.contains("洪塘中路"))
    }

    @Test
    fun `csv quotes cells containing separators and quotes`() {
        val text = AttributeCsvWriter.write(
            listOf("名称", "备注"),
            listOf(listOf("a,b", "他说\"好\"")),
        )

        val line = text.lines()[1]
        assertEquals("\"a,b\",\"他说\"\"好\"\"\"", line)
    }

    @Test
    fun `csv uses crlf line endings`() {
        // 旧版 Excel 遇到纯 LF 会把整表挤成一行；这条断言防的是“改回 appendLine”
        val text = AttributeCsvWriter.write(
            listOf("名称"),
            listOf(listOf("甲"), listOf("乙")),
        )

        val crlf = text.count { it == '\n' }
        val bare = text.replace("\r\n", "").count { it == '\n' }
        assertEquals(3, crlf, "表头 + 两行应有三个换行")
        assertEquals(0, bare, "不允许出现裸 LF")
        assertTrue(text.contains("\r\n"))
        assertFalse(text.contains("\n\n"), "不该出现空行")
    }

    @Test
    fun `csv pads short rows and drops extra cells`() {
        val text = AttributeCsvWriter.write(
            listOf("A", "B"),
            listOf(listOf("1"), listOf("1", "2", "3")),
        )

        assertEquals(listOf("A,B", "1,", "1,2"), text.removePrefix("\uFEFF").trimEnd().lines())
    }

    // ---- GeoJSON ----

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `geojson is a feature collection with properties and coordinates`() {
        val text = GeoJsonWriter.featureCollection(
            listOf(
                GeoJsonFeature(
                    properties = mapOf("名称" to "路口"),
                    geometry = GeoJsonGeometry.Point(121.54673368, 29.89258781),
                ),
            ),
        )

        val root = json.parseToJsonElement(text).jsonObject
        assertEquals("FeatureCollection", (root["type"] as JsonPrimitive).content)
        val feature = (root["features"] as JsonArray)[0].jsonObject
        assertEquals("Point", (feature["geometry"]!!.jsonObject["type"] as JsonPrimitive).content)
        val coordinates = feature["geometry"]!!.jsonObject["coordinates"] as JsonArray
        // 经度在前、7 位小数
        assertEquals(121.5467337, (coordinates[0] as JsonPrimitive).content.toDouble())
        assertEquals("路口", (feature["properties"]!!.jsonObject["名称"] as JsonPrimitive).content)
    }

    @Test
    fun `geojson keeps polygon rings and line strings`() {
        val text = GeoJsonWriter.featureCollection(
            listOf(
                GeoJsonFeature(
                    properties = emptyMap(),
                    geometry = GeoJsonGeometry.LineString(listOf(121.5 to 29.8, 121.6 to 29.9)),
                ),
                GeoJsonFeature(
                    properties = emptyMap(),
                    geometry = GeoJsonGeometry.Polygon(
                        listOf(listOf(121.5 to 29.8, 121.6 to 29.8, 121.6 to 29.9, 121.5 to 29.8)),
                    ),
                ),
            ),
        )

        val features = (json.parseToJsonElement(text).jsonObject["features"] as JsonArray)
        val line = features[0].jsonObject["geometry"]!!.jsonObject
        assertEquals("LineString", (line["type"] as JsonPrimitive).content)
        val polygon = features[1].jsonObject["geometry"]!!.jsonObject
        val rings = polygon["coordinates"] as JsonArray
        assertEquals(1, rings.size)
        assertEquals(4, (rings[0] as JsonArray).size, "面要首尾闭合，导出原样保留")
    }

    @Test
    fun `empty feature list is still a valid collection`() {
        val root = json.parseToJsonElement(GeoJsonWriter.featureCollection(emptyList())).jsonObject

        assertEquals(0, (root["features"] as JsonArray).size)
    }

    @Test
    fun `non finite coordinates do not produce invalid json`() {
        val text = GeoJsonWriter.featureCollection(
            listOf(
                GeoJsonFeature(
                    properties = emptyMap(),
                    geometry = GeoJsonGeometry.Point(Double.NaN, Double.POSITIVE_INFINITY),
                ),
            ),
        )

        val coordinates = (json.parseToJsonElement(text).jsonObject["features"] as JsonArray)[0]
            .jsonObject["geometry"]!!.jsonObject["coordinates"] as JsonArray
        assertEquals(0.0, (coordinates[0] as JsonPrimitive).content.toDouble())
        assertEquals(0.0, (coordinates[1] as JsonPrimitive).content.toDouble())
    }

    @Test
    fun `csv and geojson keep unknown keys out of the way`() {
        // 回归守卫：两个写出器都不该抛出（属性为空、几何退化是导出时的常见输入）
        assertTrue(AttributeCsvWriter.write(emptyList(), emptyList()).isNotEmpty())
        val obj = json.parseToJsonElement(
            GeoJsonWriter.featureCollection(
                listOf(GeoJsonFeature(emptyMap(), GeoJsonGeometry.Point(0.0, 0.0))),
            ),
        ) as JsonObject
        assertEquals("FeatureCollection", (obj["type"] as JsonPrimitive).content)
    }
}


