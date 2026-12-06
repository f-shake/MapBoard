package com.fshake.mapboard.domain.model

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 编辑状态的派生判断：按钮亮不亮的唯一依据。
 *
 * 这些判断错一个，界面上就会出现“点了没反应”或“能点但会失败”，所以全组合过一遍。
 */
class EditingStateTest {

    @Test
    fun defaultStateIsInactive() {
        val state = EditingState()

        assertFalse(state.active)
        assertFalse(state.canDeleteSelection)
        assertFalse(state.canAddPart)
        assertFalse(state.canDeletePart)
    }

    @Test
    fun activeWhenCreatingOrEditing() {
        assertTrue(EditingState(mode = EditMode.CREATING).active)
        assertTrue(EditingState(mode = EditMode.EDITING).active)
        assertFalse(EditingState(mode = EditMode.NONE).active)
    }

    @Test
    fun onlyVertexMidVertexAndPartCanBeDeleted() {
        listOf(EditElement.VERTEX, EditElement.MID_VERTEX).forEach { element ->
            assertTrue(EditingState(selectedElement = element).canDeleteSelection, "应可删除：$element")
        }
        // 部件要还有第二个才能删：删掉唯一部件等于把几何删空
        assertTrue(
            EditingState(selectedElement = EditElement.PART, partCount = 2).canDeleteSelection,
            "多部件时选中部件应可删除",
        )
        assertFalse(
            EditingState(selectedElement = EditElement.PART, partCount = 1).canDeleteSelection,
            "只剩一个部件时不应该允许删掉它",
        )
        listOf(EditElement.NONE, EditElement.GEOMETRY).forEach { element ->
            assertFalse(EditingState(selectedElement = element).canDeleteSelection, "不应可删除：$element")
        }
    }

    @Test
    fun addPartRequiresLineOrPolygonSession() {
        assertTrue(
            EditingState(mode = EditMode.CREATING, geometryKind = GeometryKind.LINE).canAddPart,
        )
        assertTrue(
            EditingState(mode = EditMode.EDITING, geometryKind = GeometryKind.POLYGON).canAddPart,
        )
        assertFalse(
            EditingState(mode = EditMode.EDITING, geometryKind = GeometryKind.POINT).canAddPart,
        )
        assertFalse(
            EditingState(mode = EditMode.EDITING, geometryKind = GeometryKind.UNKNOWN).canAddPart,
        )
        assertFalse(EditingState(mode = EditMode.NONE, geometryKind = GeometryKind.LINE).canAddPart)
    }

    @Test
    fun deletePartNeedsSelectedPartAndMoreThanOnePart() {
        assertTrue(
            EditingState(selectedElement = EditElement.PART, partCount = 2).canDeletePart,
        )
        assertFalse(
            EditingState(selectedElement = EditElement.PART, partCount = 1).canDeletePart,
        )
        assertFalse(
            EditingState(selectedElement = EditElement.VERTEX, partCount = 3).canDeletePart,
        )
    }
}
