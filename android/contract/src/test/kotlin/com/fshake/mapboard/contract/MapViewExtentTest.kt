package com.fshake.mapboard.contract

import com.fshake.mapboard.contract.layers.LayersCodec
import com.fshake.mapboard.contract.layers.LayersDecodeResult
import com.fshake.mapboard.contract.layers.MapViewExtent
import com.fshake.mapboard.contract.layers.MapViewExtentParseResult
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 双重编码的 MapViewExtentJson 解析用例。 */
class MapViewExtentTest {

    @Test
    fun parsesDoubleEncodedEnvelope() {
        val bytes = ContractTestFixtures.resourceBytes("layers-25.json")
        val project = when (val result = LayersCodec.decode(bytes)) {
            is LayersDecodeResult.Success -> result.project
            is LayersDecodeResult.Failure -> throw AssertionError("golden 解码失败：${result.error.code}")
        }
        val raw = project.mapViewExtentJson ?: throw AssertionError("golden 缺少 MapViewExtentJson")
        val parsed = MapViewExtent.parseExtentJson(raw)
        assertTrue(parsed is MapViewExtentParseResult.Valid, "预期解析成功，实际 $parsed")
        val extent = (parsed as MapViewExtentParseResult.Valid).extent
        val expected = ContractTestFixtures.fixtureExpectation("layers-25.json")
            .getValue("mapViewExtent")
            .jsonObject
        assertEquals(expected.getValue("xmin").jsonPrimitive.double, extent.xmin, 0.0)
        assertEquals(expected.getValue("ymin").jsonPrimitive.double, extent.ymin, 0.0)
        assertEquals(expected.getValue("xmax").jsonPrimitive.double, extent.xmax, 0.0)
        assertEquals(expected.getValue("ymax").jsonPrimitive.double, extent.ymax, 0.0)
        assertEquals(102100, extent.wkid)
        assertEquals(3857, extent.latestWkid)
    }

    @Test
    fun latestWkidIsOptional() {
        val json = """{"xmin":1.0,"ymin":2.0,"xmax":3.0,"ymax":4.0,"spatialReference":{"wkid":4326}}"""
        val parsed = MapViewExtent.parseExtentJson(json)
        assertTrue(parsed is MapViewExtentParseResult.Valid, "预期解析成功，实际 $parsed")
        val extent = (parsed as MapViewExtentParseResult.Valid).extent
        assertEquals(4326, extent.wkid)
        assertNull(extent.latestWkid)
    }

    @Test
    fun missingSpatialReferenceIsNull() {
        val json = """{"xmin":1.0,"ymin":2.0,"xmax":3.0,"ymax":4.0}"""
        val parsed = MapViewExtent.parseExtentJson(json)
        assertTrue(parsed is MapViewExtentParseResult.Invalid)
        val detail = (parsed as MapViewExtentParseResult.Invalid).detail
        assertNotNull(detail)
        assertTrue(detail.contains("spatialReference"))
    }

    @Test
    fun nonNumericBoundsIsNull() {
        val json = """{"xmin":"1","ymin":2.0,"xmax":3.0,"ymax":4.0,"spatialReference":{"wkid":4326}}"""
        val parsed = MapViewExtent.parseExtentJson(json)
        assertTrue(parsed is MapViewExtentParseResult.Invalid)
        assertTrue((parsed as MapViewExtentParseResult.Invalid).detail.contains("xmin"))
    }
}
