package com.fshake.mapboard.contract

import com.fshake.mapboard.contract.layers.LayersCodec
import com.fshake.mapboard.contract.layers.LayersDecodeResult
import com.fshake.mapboard.contract.layers.LayersProject
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test

/**
 * 用两份真实 layers.json 与 expectations.json 做端到端断言。
 *
 * 期望值全部来自 expectations.json，不在测试里另抄一份口径；
 * 断言失败信息会打印第一个差异项，方便定位是夹具变了还是解码器偏了。
 */
class GoldenLayersTest {

    @Test
    fun golden25MatchesExpectations() {
        verifyFixture("layers-25.json")
    }

    @Test
    fun golden27MatchesExpectations() {
        verifyFixture("layers-27.json")
    }

    @Test
    fun fixturesAreUnmodified() {
        for (fileName in listOf("layers-25.json", "layers-27.json")) {
            val expectation = ContractTestFixtures.fixtureExpectation(fileName)
            val bytes = ContractTestFixtures.resourceBytes(fileName)
            val expectedLength = expectation.getValue("byteLength").jsonPrimitive.int
            assertEquals(expectedLength, bytes.size, "夹具 $fileName 的字节数被改动")
            val actualSha = java.security.MessageDigest.getInstance("SHA-256")
                .digest(bytes)
                .joinToString("") { "%02x".format(it) }
            assertEquals(
                expectation.getValue("sha256").jsonPrimitive.content,
                actualSha,
                "夹具 $fileName 的内容被改动（字节数相同也算）",
            )
        }
    }

    private fun verifyFixture(fileName: String) {
        val bytes = ContractTestFixtures.resourceBytes(fileName)
        val expectation = ContractTestFixtures.fixtureExpectation(fileName)
        val project = when (val result = LayersCodec.decode(bytes)) {
            is LayersDecodeResult.Success -> result.project
            is LayersDecodeResult.Failure -> throw AssertionError(
                "$fileName 解码失败：${result.error.code} ${result.error.message}",
            )
        }

        assertEquals(
            expectation.getValue("byteLength").jsonPrimitive.int,
            bytes.size,
            "$fileName 字节数不符",
        )
        assertEquals(expectation.getValue("layerCount").jsonPrimitive.int, project.layers.size)
        assertEquals(expectation.getValue("selectedIndex").jsonPrimitive.int, project.selectedIndex)

        assertList("layerNames", expectation.getValue("layerNames").jsonArray.map { it.jsonPrimitive.content }, project.layers.map { it.name })
        assertList(
            "sourceNames",
            expectation.getValue("sourceNames").jsonArray.map { it.jsonPrimitive.content },
            project.layers.map { it.sourceName },
        )
        assertList(
            "fieldCounts",
            expectation.getValue("fieldCounts").jsonArray.map { it.jsonPrimitive.int },
            project.layers.map { it.fields.size },
        )
        assertEquals(
            expectation.getValue("fieldTotal").jsonPrimitive.double.toInt(),
            project.layers.sumOf { it.fields.size },
            "fieldTotal 不符",
        )

        val typeCounts = project.layers.flatMap { it.fields }
            .groupingBy { it.type.toString() }
            .eachCount()
        assertEquals(
            expectation.getValue("fieldTypeCounts").jsonObject.mapValues { it.value.jsonPrimitive.int },
            typeCounts,
            "fieldTypeCounts 不符",
        )
        assertEquals(
            expectation.getValue("layerVisibleFalse").jsonPrimitive.int,
            project.layers.count { !it.layerVisible },
            "LayerVisible=false 的图层数不符",
        )
        assertEquals(
            expectation.getValue("labelTotal").jsonPrimitive.int,
            project.layers.sumOf { it.labels.size },
            "labelTotal 不符",
        )
        assertList(
            "symbolCounts",
            expectation.getValue("symbolCounts").jsonArray.map { it.jsonPrimitive.int },
            project.layers.map { it.renderer.symbols.size },
        )
        assertEquals(
            expectation.getValue("symbolTotal").jsonPrimitive.int,
            project.layers.sumOf { it.renderer.symbols.size },
            "symbolTotal 不符",
        )

        val rawRoot = ContractJson.parseToJsonElement(String(bytes, Charsets.UTF_8).removePrefix("\uFEFF"))
        val rawLayers = rawRoot.jsonObject.getValue("Layers").jsonArray
        val labelsNullLayers = rawLayers.count { it is JsonObject && it["Labels"] is JsonNull }
        assertEquals(
            expectation.getValue("labelsNullLayers").jsonPrimitive.int,
            labelsNullLayers,
            "Labels 显式 null 的图层数不符",
        )
        val keyUnion = rawLayers.filterIsInstance<JsonObject>().flatMap { it.keys }.toSet()
        assertEquals(
            expectation.getValue("layerKeyUnion").jsonArray.map { it.jsonPrimitive.content }.toSet(),
            keyUnion,
            "图层键并集不符",
        )

        assertExtent(fileName, expectation, project)
        assertEquals(0, project.warnings.size, "$fileName 不应产生警告：${project.warnings}")
    }

    private fun assertExtent(fileName: String, expectation: JsonObject, project: LayersProject) {
        val expected = expectation.getValue("mapViewExtent").jsonObject
        val extent = project.mapViewExtent
        assertNotNull(extent, "$fileName 的 MapViewExtent 解析结果为空（原文 ${project.mapViewExtentJson}）")
        assertEquals(expected.getValue("xmin").jsonPrimitive.double, extent!!.xmin, 0.0)
        assertEquals(expected.getValue("ymin").jsonPrimitive.double, extent.ymin, 0.0)
        assertEquals(expected.getValue("xmax").jsonPrimitive.double, extent.xmax, 0.0)
        assertEquals(expected.getValue("ymax").jsonPrimitive.double, extent.ymax, 0.0)
        assertEquals(expected.getValue("wkid").jsonPrimitive.int, extent.wkid)
        assertEquals(expected.getValue("latestWkid").jsonPrimitive.int, extent.latestWkid)
    }

    /** 逐项比较，失败时打印第一个差异项与两边长度。 */
    private fun assertList(label: String, expected: List<*>, actual: List<*>) {
        val common = minOf(expected.size, actual.size)
        val firstDiff = (0 until common).firstOrNull { expected[it] != actual[it] }
            ?: if (expected.size != actual.size) common else null
        if (firstDiff != null) {
            throw AssertionError(
                "$label 第 $firstDiff 项不一致：期望 ${expected.getOrNull(firstDiff)}，" +
                    "实际 ${actual.getOrNull(firstDiff)}（长度 期望 ${expected.size} / 实际 ${actual.size}）",
            )
        }
    }
}
