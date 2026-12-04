package com.fshake.mapboard.contract

import com.fshake.mapboard.contract.layers.FieldInfo
import com.fshake.mapboard.contract.layers.LayersCodec
import com.fshake.mapboard.contract.layers.LayersDecodeException
import com.fshake.mapboard.contract.layers.LayersDecodeResult
import com.fshake.mapboard.contract.layers.LayersErrorCode
import com.fshake.mapboard.contract.layers.LayersProject
import com.fshake.mapboard.contract.layers.LayersWarning
import com.fshake.mapboard.contract.layers.UniqueValueRendererInfo
import com.fshake.mapboard.contract.layers.fieldInfoTypeOrNull
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** layers.json 手写解码的语义用例（对齐计划 §4.1 的表格）。 */
class LayersCodecTest {

    private fun success(text: String): LayersProject = when (val result = LayersCodec.decode(text)) {
        is LayersDecodeResult.Success -> result.project
        is LayersDecodeResult.Failure -> throw AssertionError(
            "预期解码成功，实际失败：${result.error.code} ${result.error.message}",
        )
    }

    private fun failure(text: String): LayersDecodeException = when (val result = LayersCodec.decode(text)) {
        is LayersDecodeResult.Success -> throw AssertionError("预期解码失败，实际成功")
        is LayersDecodeResult.Failure -> result.error
    }

    @Test
    fun missingLayersKeyYieldsEmptyProject() {
        val project = success("""{"SelectedIndex":0}""")
        assertEquals(0, project.layers.size)
        assertNull(project.mapViewExtent)
        assertNull(project.mapViewExtentJson)
        assertEquals(1, project.warnings.filterIsInstance<LayersWarning.InvalidMapViewExtent>().size)
    }

    @Test
    fun nullLayersIsCorrupt() {
        assertEquals(LayersErrorCode.LAYERS_IS_NULL, failure("""{"Layers":null}""").code)
    }

    @Test
    fun layersObjectIsCorrupt() {
        assertEquals(LayersErrorCode.LAYERS_NOT_ARRAY, failure("""{"Layers":{}}""").code)
    }

    @Test
    fun nonObjectElementsAreSkipped() {
        val project = success("""{"Layers":[null,1,"x",{},[]]}""")
        assertEquals(1, project.layers.size)
        val skipped = project.warnings.filterIsInstance<LayersWarning.NonObjectLayerSkipped>()
        assertEquals(4, skipped.size)
        assertEquals(listOf(0, 1, 2, 4), skipped.map { it.elementIndex })
    }

    @Test
    fun selectedIndexMissingIsZero() {
        assertEquals(0, success("""{"Layers":[]}""").selectedIndex)
    }

    @Test
    fun selectedIndexNullIsZero() {
        assertEquals(0, success("""{"SelectedIndex":null}""").selectedIndex)
    }

    @Test
    fun selectedIndexFloatTokenIsCorrupt() {
        assertEquals(
            LayersErrorCode.SELECTED_INDEX_NOT_INTEGER,
            failure("""{"SelectedIndex":1.0}""").code,
        )
    }

    @Test
    fun selectedIndexStringIsCorrupt() {
        assertEquals(
            LayersErrorCode.SELECTED_INDEX_NOT_INTEGER,
            failure("""{"SelectedIndex":"1"}""").code,
        )
    }

    @Test
    fun selectedIndexNegativeIsPreserved() {
        val project = success("""{"SelectedIndex":-1}""")
        assertEquals(-1, project.selectedIndex)
    }

    @Test
    fun selectedIndexOverflowIsCorrupt() {
        assertEquals(
            LayersErrorCode.SELECTED_INDEX_OUT_OF_RANGE,
            failure("""{"SelectedIndex":2147483648}""").code,
        )
    }

    @Test
    fun mapViewExtentWrongTypeIsIgnored() {
        val project = success("""{"MapViewExtentJson":123,"Layers":[]}""")
        assertNull(project.mapViewExtent)
        val warnings = project.warnings.filterIsInstance<LayersWarning.InvalidMapViewExtent>()
        assertEquals(1, warnings.size)
        assertTrue(warnings.single().detail.contains("不是字符串"))
    }

    @Test
    fun mapViewExtentInvalidInnerJsonKeepsRawString() {
        val project = success("""{"MapViewExtentJson":"{not json","Layers":[]}""")
        assertNull(project.mapViewExtent)
        assertEquals("{not json", project.mapViewExtentJson)
        assertEquals(1, project.warnings.filterIsInstance<LayersWarning.InvalidMapViewExtent>().size)
    }

    @Test
    fun unknownKeysAreIgnored() {
        val text = """
            {
              "Type": "Shapefile",
              "Layers": [
                {
                  "Name": "旧图层",
                  "SourceName": "T1",
                  "ServiceParameters": {"a": 1},
                  "Symbols": {"x": {}}
                }
              ]
            }
        """.trimIndent()
        val project = success(text)
        assertEquals(1, project.layers.size)
        assertEquals("旧图层", project.layers.single().name)
        val nonExtentWarnings = project.warnings.filterNot { it is LayersWarning.InvalidMapViewExtent }
        assertTrue(nonExtentWarnings.isEmpty(), "未知键必须被静默忽略，实际警告：$nonExtentWarnings")
    }

    @Test
    fun missingSourceNameIsNullWithWarning() {
        val project = success(ContractTestFixtures.layersJson(ContractTestFixtures.layer("没有表名")))
        val layer = project.layers.single()
        assertNull(layer.sourceName)
        val warnings = project.warnings.filterIsInstance<LayersWarning.MissingSourceName>()
        assertEquals(1, warnings.size)
        assertEquals(0, warnings.single().layerIndex)
        assertEquals("没有表名", warnings.single().layerName)
    }

    @Test
    fun nullRendererDefaultsWithWarning() {
        val project = success(
            """{"Layers":[{"Name":"x","SourceName":"T1","Renderer":null}]}""",
        )
        assertEquals(UniqueValueRendererInfo(), project.layers.single().renderer)
        val defaulted = project.warnings.filterIsInstance<LayersWarning.DefaultedObject>()
        assertEquals(1, defaulted.size)
        assertEquals("Renderer", defaulted.single().field)
    }

    @Test
    fun nullColorIsCorrupt() {
        val error = failure(
            """{"Layers":[{"Name":"x","SourceName":"T1","Renderer":{"DefaultSymbol":{"FillColor":null}}}]}""",
        )
        assertEquals(LayersErrorCode.COLOR_IS_NULL, error.code)
        assertEquals(0, error.index)
        assertEquals("Renderer.DefaultSymbol.FillColor", error.field)
    }

    @Test
    fun layerOrderAndNamesPreserved() {
        val text = """{"Layers":[
            {"Name":"C","SourceName":"T3"},
            {"Name":"B","SourceName":"T2"},
            {"Name":"A","SourceName":"T1"}
        ]}"""
        val project = success(text)
        assertEquals(listOf("C", "B", "A"), project.layers.map { it.name })
        assertEquals(listOf("T3", "T2", "T1"), project.layers.map { it.sourceName })
    }

    @Test
    fun fieldsAndLabelsNullTolerated() {
        val project = success(
            """{"Layers":[{"Name":"x","SourceName":"T1","Fields":null,"Labels":null}]}""",
        )
        val layer = project.layers.single()
        assertTrue(layer.fields.isEmpty())
        assertTrue(layer.labels.isEmpty())
        val nonExtentWarnings = project.warnings.filterNot { it is LayersWarning.InvalidMapViewExtent }
        assertTrue(nonExtentWarnings.isEmpty(), "Fields/Labels 的 null 是合法的，不该有警告：$nonExtentWarnings")
    }

    @Test
    fun trailingCommaCommentsSingleQuotesAccepted() {
        val text = """
            {
              // Newtonsoft 能读的三种宽容写法
              "Layers": [],
              'Unknown': 'x',
            }
        """.trimIndent()
        val project = success(text)
        assertEquals(0, project.layers.size)
    }

    @Test
    fun bomAndCrlfAccepted() {
        val text = "\uFEFF{\r\n  \"Layers\": []\r\n}"
        val project = when (val result = LayersCodec.decode(text.toByteArray(Charsets.UTF_8))) {
            is LayersDecodeResult.Success -> result.project
            is LayersDecodeResult.Failure -> throw AssertionError("BOM + CRLF 应能解码，实际 ${result.error.code}")
        }
        assertEquals(0, project.layers.size)
    }

    @Test
    fun typeIntsPreserved() {
        val text = """{"Layers":[{"Name":"x","SourceName":"T1","Fields":[
            {"DisplayName":"a","Name":"F0","Type":0},
            {"DisplayName":"b","Name":"F1","Type":1},
            {"DisplayName":"c","Name":"F2","Type":2},
            {"DisplayName":"d","Name":"F3","Type":3},
            {"DisplayName":"e","Name":"F4","Type":4},
            {"DisplayName":"f","Name":"F9","Type":9}
        ]}]}"""
        val project = success(text)
        val fields: List<FieldInfo> = project.layers.single().fields
        assertEquals(listOf(0, 1, 2, 3, 4, 9), fields.map { it.type })
        assertEquals("F3", fields[3].name)
        assertEquals("d", fields[3].displayName)
        assertNotNull(fieldInfoTypeOrNull(4))
        assertNull(fieldInfoTypeOrNull(9))
    }
}
