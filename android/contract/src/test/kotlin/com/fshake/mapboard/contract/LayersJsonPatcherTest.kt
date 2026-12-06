package com.fshake.mapboard.contract

import com.fshake.mapboard.contract.layers.LayersCodec
import com.fshake.mapboard.contract.layers.LayersJsonPatcher
import com.fshake.mapboard.contract.layers.LayersJsonPatcher.Patch
import com.fshake.mapboard.contract.layers.MapViewExtent
import com.fshake.mapboard.contract.layers.MapViewExtentParseResult
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * layers.json 的树编辑：只改目标节点、其余原样保留，改完还能被解码器读回。
 */
class LayersJsonPatcherTest {

    private val renderer = """
        "Renderer":{"DefaultSymbol":{"FillColor":"Red","LineColor":"Red","Size":6.0,"OutlineWidth":2.0},
        "KeyFieldName":null,"Symbols":{"主干道":{"FillColor":"Green","Size":6.0,"OutlineWidth":2.0}}},
        "Labels":[{"Expression":"${'$'}feature.Name","FontSize":10.0,"UseRawJson":false}]
    """.trimIndent()

    private val sample = ContractTestFixtures.layersJson(
        ContractTestFixtures.layer("道路", "T1", "$renderer,\"FutureKey\":42"),
        ContractTestFixtures.layer("水系", "T2", "\"LayerVisible\":false"),
        ContractTestFixtures.layer("无源", null, ""),
    )

    private fun patch(vararg patches: Patch): String = LayersJsonPatcher.apply(sample, patches.toList())

    private fun decode(text: String) = LayersCodec.decodeOrThrow(text)

    @Test
    fun `visibility is written to LayerVisible and unknown keys survive`() {
        val text = patch(Patch.SetVisible("T2", true))

        val project = decode(text)
        assertTrue(project.layers[1].layerVisible)
        // 未知键原样保留：这一条是“能不能回到桌面继续用”的底线
        assertTrue(text.contains("\"FutureKey\": 42"), text)
        // 三个图层都还在（第三个缺 SourceName 会记警告，那是样本自带的）
        assertEquals(listOf("T1", "T2", null), project.layers.map { it.sourceName })
    }

    @Test
    fun `clean group is written as null`() {
        val text = patch(Patch.SetGroup("T1", "道路组"), Patch.SetGroup("T2", null))

        val project = decode(text)
        assertEquals("道路组", project.layers[0].group)
        assertNull(project.layers[1].group)
    }

    @Test
    fun `order follows the given source names and keeps the rest`() {
        val text = patch(Patch.SetOrder(listOf("T2", "T1")))

        val project = decode(text)
        assertEquals(listOf("T2", "T1", null), project.layers.map { it.sourceName })
    }

    @Test
    fun `unknown source name is skipped instead of failing`() {
        val text = patch(Patch.SetVisible("不存在", false))

        assertEquals(3, decode(text).layers.size)
    }

    @Test
    fun `symbol color is written as net color string on both fill and line`() {
        val text = patch(Patch.SetSymbolColor("T1", null, 0xFF3366AA.toInt()))

        val symbol = decode(text).layers[0].renderer.defaultSymbol
        assertEquals(0xFF3366AA.toInt(), symbol?.fillColor?.argb)
        assertEquals(0xFF3366AA.toInt(), symbol?.lineColor?.argb)
    }

    @Test
    fun `symbol color targets one class when a key is given`() {
        val text = patch(Patch.SetSymbolColor("T1", "主干道", 0xFF00FF00.toInt()))

        val renderer = decode(text).layers[0].renderer
        assertEquals(0xFF00FF00.toInt(), renderer.symbols["主干道"]?.fillColor?.argb)
        // 默认符号不被牵连
        assertEquals(0xFFFF0000.toInt(), renderer.defaultSymbol?.fillColor?.argb)
    }

    @Test
    fun `size and width update only the requested field`() {
        val text = patch(Patch.SetSymbolSize("T1", null, 12.0), Patch.SetSymbolWidth("T1", null, 3.5))

        val symbol = decode(text).layers[0].renderer.defaultSymbol
        assertEquals(12.0, symbol?.size)
        assertEquals(3.5, symbol?.outlineWidth)
    }

    @Test
    fun `classify field can be set and cleared`() {
        val set = patch(Patch.SetClassifyField("T1", "Type"))
        assertEquals("Type", decode(set).layers[0].renderer.keyFieldName)

        val cleared = patch(Patch.SetClassifyField("T1", null))
        assertNull(decode(cleared).layers[0].renderer.keyFieldName)
    }

    @Test
    fun `labels can be turned off and on`() {
        val off = patch(Patch.SetLabels("T1", enabled = false))
        assertTrue(decode(off).layers[0].labels.isEmpty())

        val on = patch(Patch.SetLabels("T1", enabled = true, field = "Name", fontSize = 14.0))
        val labels = decode(on).layers[0].labels
        assertEquals(1, labels.size)
        assertEquals("\$feature.Name", labels[0].expression)
        assertEquals(14.0, labels[0].fontSize)
    }

    @Test
    fun `enabling labels without a field keeps the existing expression`() {
        val text = patch(Patch.SetLabels("T1", enabled = true, fontSize = 16.0))

        val labels = decode(text).layers[0].labels
        assertEquals("\$feature.Name", labels[0].expression)
        assertEquals(16.0, labels[0].fontSize)
    }

    @Test
    fun `viewpoint round trips through the double encoded string`() {
        val extent = MapViewExtent(
            xmin = -20_037_619.66,
            ymin = -12_739_897.28,
            xmax = 20_037_397.02,
            ymax = 12_739_897.28,
            wkid = 102100,
            latestWkid = 3857,
        )

        val text = patch(Patch.SetViewpoint(extent))
        val project = decode(text)

        assertEquals(extent, project.mapViewExtent)
        // 仍然是字符串，不是对象：换一种形态 .NET 就读不出来
        val root = ContractJson.parseToJsonElement(text) as JsonObject
        assertTrue((root["MapViewExtentJson"] as JsonPrimitive).isString)
        assertTrue(
            MapViewExtent.parseExtentJson(project.mapViewExtentJson.orEmpty()) is MapViewExtentParseResult.Valid,
        )
    }

    @Test
    fun `selected index is written as an integer token`() {
        val text = patch(Patch.SetSelectedIndex(2))

        assertEquals(2, decode(text).selectedIndex)
        // `2.0` 会被解码器判成损坏，这里必须写整数
        assertTrue(text.contains("\"SelectedIndex\": 2"), text)
        assertFalse(text.contains("\"SelectedIndex\": 2.0"), text)
    }

    @Test
    fun `large coordinates are written without scientific notation`() {
        val extent = MapViewExtent(-20_037_619.662280038, -1.0, 20_037_397.02329845, 1.0, 102100, null)

        val text = patch(Patch.SetViewpoint(extent))

        assertFalse(text.contains("E7"), text)
        assertFalse(text.contains("e7"), text)
    }

    @Test
    fun `broken input is rejected instead of silently producing garbage`() {
        val error = runCatching { LayersJsonPatcher.apply("{不是JSON", emptyList()) }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun `removing a layer drops only that entry and keeps the rest verbatim`() {
        val text = patch(Patch.RemoveLayer("T1"))

        val project = decode(text)
        assertEquals(listOf("T2", null), project.layers.map { it.sourceName })
        // 兄弟图层上的未知键同样要原样活着
        assertTrue(decode(text).layers[0].layerVisible.not())
        // 删掉的是第 0 个，原来选中的也是第 0 个：选中跟着清空
        assertEquals(-1, project.selectedIndex)
    }

    @Test
    fun `removing a layer before the selected one shifts the selection`() {
        val sampleWithSelection = ContractTestFixtures.layersJson(
            ContractTestFixtures.layer("道路", "T1", ""),
            ContractTestFixtures.layer("水系", "T2", ""),
            selectedIndex = 1,
        )

        val text = LayersJsonPatcher.apply(sampleWithSelection, listOf(Patch.RemoveLayer("T1")))

        assertEquals(listOf("T2"), decode(text).layers.map { it.sourceName })
        // 选中的是“水系”，它从第 1 个挪到第 0 个，选中必须跟着走
        assertEquals(0, decode(text).selectedIndex)
    }

    @Test
    fun `removing the selected layer clears the selection`() {
        val sampleWithSelection = ContractTestFixtures.layersJson(
            ContractTestFixtures.layer("道路", "T1", ""),
            ContractTestFixtures.layer("水系", "T2", ""),
            selectedIndex = 1,
        )

        val text = LayersJsonPatcher.apply(sampleWithSelection, listOf(Patch.RemoveLayer("T2")))

        assertEquals(listOf("T1"), decode(text).layers.map { it.sourceName })
        assertEquals(-1, decode(text).selectedIndex)
    }

    @Test
    fun `removing an unknown layer leaves the file byte identical`() {
        val text = patch(Patch.RemoveLayer("不存在"))

        assertEquals(sample, text)
    }
}
