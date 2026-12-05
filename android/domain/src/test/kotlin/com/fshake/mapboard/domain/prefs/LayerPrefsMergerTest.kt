package com.fshake.mapboard.domain.prefs

import com.fshake.mapboard.contract.layers.LayerInfo
import com.fshake.mapboard.contract.layers.MapViewExtent
import com.fshake.mapboard.domain.model.LayerEntry
import com.fshake.mapboard.domain.model.LayerId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 偏好合并：播种、本地优先、缺 id 跳过、选中项三级回落、消失的键保留。
 */
class LayerPrefsMergerTest {

    private fun layer(source: String?, visible: Boolean = true) =
        LayerInfo(sourceName = source, layerVisible = visible)

    private fun entry(id: String, visible: Boolean) = LayerEntry(
        id = LayerId(id),
        info = LayerInfo(sourceName = id),
        visible = visible,
    )

    @Test
    fun firstTimeUsesJsonVisibility() {
        val merged = LayerPrefsMerger.merge(
            listOf(layer("T1", visible = true), layer("T2", visible = false)),
            LayerPrefs.EMPTY,
        )

        assertEquals(listOf(true, false), merged.map { it.visible })
    }

    @Test
    fun localValueWinsOverJson() {
        val merged = LayerPrefsMerger.merge(
            listOf(layer("T1", visible = true)),
            LayerPrefs(layers = mapOf("T1" to false)),
        )

        assertFalse(merged.single().visible)
    }

    @Test
    fun missingSourceNameIsSkipped() {
        val merged = LayerPrefsMerger.merge(
            listOf(layer("T1"), layer(null), layer("")),
            LayerPrefs.EMPTY,
        )

        assertEquals(listOf("T1"), merged.map { it.id.value })
    }

    @Test
    fun selectedIndexResolvesByLayerIdFirst() {
        val entries = listOf(entry("A", true), entry("B", true), entry("C", true))
        val prefs = LayerPrefs(selectedIndex = 0, selectedLayerId = "C")

        assertEquals(2, LayerPrefsMerger.resolveSelectedIndex(entries, prefs, jsonSelectedIndex = 1))
    }

    @Test
    fun selectedIndexFallsBackToStoredNumber() {
        val entries = listOf(entry("A", true), entry("B", true))
        val prefs = LayerPrefs(selectedIndex = 1, selectedLayerId = "已删除")

        assertEquals(1, LayerPrefsMerger.resolveSelectedIndex(entries, prefs, jsonSelectedIndex = 0))
    }

    @Test
    fun selectedIndexFallsBackToJson() {
        val entries = listOf(entry("A", true), entry("B", true))
        val prefs = LayerPrefs(selectedIndex = 9, selectedLayerId = "已删除")

        assertEquals(0, LayerPrefsMerger.resolveSelectedIndex(entries, prefs, jsonSelectedIndex = 0))
    }

    @Test
    fun outOfRangeSelectionBecomesMinusOne() {
        val entries = listOf(entry("A", true))
        assertEquals(-1, LayerPrefsMerger.resolveSelectedIndex(entries, LayerPrefs.EMPTY, jsonSelectedIndex = 5))
    }

    @Test
    fun viewpointUsesLocalThenJson() {
        val local = MapViewExtent(1.0, 2.0, 3.0, 4.0, 102100, 3857)
        val json = MapViewExtent(5.0, 6.0, 7.0, 8.0, 102100, null)

        assertEquals(local, LayerPrefsMerger.resolveViewpoint(LayerPrefs(viewpoint = local), json))
        assertEquals(json, LayerPrefsMerger.resolveViewpoint(LayerPrefs.EMPTY, json))
        assertNull(LayerPrefsMerger.resolveViewpoint(LayerPrefs.EMPTY, null))
    }

    @Test
    fun captureKeepsKeysOfLayersThatDisappeared() {
        val base = LayerPrefs(layers = mapOf("已删除" to true, "T1" to true))
        val captured = LayerPrefsMerger.capture(
            entries = listOf(entry("T1", false)),
            base = base,
            expandedGroups = setOf("POV"),
            viewpoint = null,
            selectedIndex = 0,
        )

        assertEquals(mapOf("已删除" to true, "T1" to false), captured.layers)
        assertEquals(setOf("POV"), captured.expandedGroups)
        assertEquals("T1", captured.selectedLayerId)
        assertTrue(captured.viewpoint == null)
    }

    @Test
    fun captureFallsBackToBaseWhenNewValueIsMissing() {
        // 没有新视点、也没有选中图层时要沿用 base，不能把用户原来的视点/选中清掉
        val baseExtent = MapViewExtent(1.0, 2.0, 3.0, 4.0, 102100, null)
        val base = LayerPrefs(
            layers = mapOf("T1" to true),
            viewpoint = baseExtent,
            selectedLayerId = "T9",
        )

        val captured = LayerPrefsMerger.capture(
            entries = listOf(entry("T1", true)),
            base = base,
            expandedGroups = emptySet(),
            viewpoint = null,
            selectedIndex = -1,
        )

        assertEquals(baseExtent, captured.viewpoint)
        assertEquals("T9", captured.selectedLayerId)
    }
}
