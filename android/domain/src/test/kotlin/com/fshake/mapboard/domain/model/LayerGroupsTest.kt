package com.fshake.mapboard.domain.model

import com.fshake.mapboard.contract.layers.LayerInfo
import com.fshake.mapboard.domain.prefs.LayerPrefs
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 分组与三态：默认组在最前、组序按首次出现、点组头的目标状态。
 */
class LayerGroupsTest {

    private fun entry(id: String, group: String?, visible: Boolean) = LayerEntry(
        id = LayerId(id),
        info = LayerInfo(sourceName = id, group = group, name = id),
        visible = visible,
    )

    @Test
    fun ungroupedGroupIsFirst() {
        val groups = LayerGroups.build(
            listOf(entry("A", "POV", true), entry("B", null, true)),
            emptySet(),
        )

        assertEquals(listOf("（无）", "POV"), groups.map { it.name })
    }

    @Test
    fun ungroupedCollapseIsHonoured() {
        // 默认展开是靠偏好默认值表达的，从偏好里去掉之后必须真的收起
        val groups = LayerGroups.build(listOf(entry("B", null, true)), emptySet())

        assertFalse(groups.single().expanded)
    }

    @Test
    fun ungroupedIsExpandedByDefault() {
        assertTrue(LayerGroups.UNGROUPED in LayerPrefs.EMPTY.expandedGroups)

        val groups = LayerGroups.build(listOf(entry("B", null, true)), LayerPrefs.EMPTY.expandedGroups)

        assertTrue(groups.single().expanded)
    }

    @Test
    fun groupOrderFollowsFirstAppearance() {
        val groups = LayerGroups.build(
            listOf(entry("A", "历史", true), entry("B", "内部", true), entry("C", "历史", false)),
            emptySet(),
        )

        assertEquals(listOf("历史", "内部"), groups.map { it.name })
        assertEquals(2, groups.first().layers.size)
    }

    @Test
    fun allVisibleWhenEveryLayerOn() {
        val groups = LayerGroups.build(
            listOf(entry("A", "POV", true), entry("B", "POV", true)),
            emptySet(),
        )

        assertEquals(GroupVisibility.AllVisible, groups.single().visibility)
    }

    @Test
    fun mixedWhenSomeOff() {
        val groups = LayerGroups.build(
            listOf(entry("A", "POV", true), entry("B", "POV", false)),
            emptySet(),
        )

        assertEquals(GroupVisibility.Mixed, groups.single().visibility)
    }

    @Test
    fun allHiddenWhenEveryLayerOff() {
        val groups = LayerGroups.build(
            listOf(entry("A", "POV", false)),
            emptySet(),
        )

        assertEquals(GroupVisibility.AllHidden, groups.single().visibility)
    }

    @Test
    fun targetVisibilityToggles() {
        assertFalse(LayerGroups.targetVisibility(GroupVisibility.AllVisible))
        assertTrue(LayerGroups.targetVisibility(GroupVisibility.AllHidden))
        assertTrue(LayerGroups.targetVisibility(GroupVisibility.Mixed))
    }

    @Test
    fun expandedGroupsComeFromPrefs() {
        val groups = LayerGroups.build(
            listOf(entry("A", "POV", true)),
            setOf("POV"),
        )

        assertTrue(groups.single().expanded)
    }
}
