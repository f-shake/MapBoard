package com.fshake.mapboard.domain.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 撤销/重做栈的语义。
 *
 * 这里有一条容易漏的规则：撤销“删除”后要素是新 OID 加回来的，栈顶命令必须跟着改，
 * 否则重做会删错对象。单测把它钉死。
 */
class EditHistoryTest {

    private fun add(objectId: Long): EditCommand =
        EditCommand.AddFeature(LayerId("L"), objectId, emptyMap(), "{}")

    private fun remove(objectId: Long): EditCommand =
        EditCommand.DeleteFeature(LayerId("L"), objectId, emptyMap(), "{}")

    @Test
    fun freshHistoryCannotUndoOrRedo() {
        val history = EditHistory()

        assertFalse(history.state.canUndo)
        assertFalse(history.state.canRedo)
        assertEquals(0, history.state.undoCount)
        assertNull(history.takeUndo())
        assertNull(history.takeRedo())
    }

    @Test
    fun recordEnablesUndo() {
        val history = EditHistory()

        history.record(add(1))

        assertTrue(history.state.canUndo)
        assertFalse(history.state.canRedo)
        assertEquals(1, history.state.undoCount)
    }

    @Test
    fun undoMovesCommandToRedoStackAndRedoMovesItBack() {
        val history = EditHistory()
        val command = add(1)
        history.record(command)

        assertEquals(command, history.takeUndo())
        assertFalse(history.state.canUndo)
        assertTrue(history.state.canRedo)

        assertEquals(command, history.takeRedo())
        assertTrue(history.state.canUndo)
        assertFalse(history.state.canRedo)
    }

    @Test
    fun newRecordClearsRedoStack() {
        val history = EditHistory()
        history.record(add(1))
        history.takeUndo()
        assertTrue(history.state.canRedo)

        history.record(add(2))

        assertFalse(history.state.canRedo)
        assertEquals(0, history.state.redoCount)
    }

    @Test
    fun oldestCommandsAreDroppedBeyondLimit() {
        val history = EditHistory(maxSize = 3)

        history.record(add(1))
        history.record(add(2))
        history.record(add(3))
        history.record(add(4))

        assertEquals(3, history.state.undoCount)
        assertEquals(4L, (history.takeUndo() as EditCommand.AddFeature).objectId)
        assertEquals(3L, (history.takeUndo() as EditCommand.AddFeature).objectId)
        assertEquals(2L, (history.takeUndo() as EditCommand.AddFeature).objectId)
        assertNull(history.takeUndo())
    }

    @Test
    fun failedUndoCanBePutBack() {
        val history = EditHistory()
        val command = add(1)
        history.record(command)
        val taken = history.takeUndo()

        history.restoreUndo(taken!!)

        assertTrue(history.state.canUndo)
        assertFalse(history.state.canRedo)
        assertEquals(command, history.takeUndo())
    }

    @Test
    fun failedRedoCanBePutBack() {
        val history = EditHistory()
        history.record(add(1))
        history.takeUndo()
        val taken = history.takeRedo()

        history.restoreRedo(taken!!)

        assertTrue(history.state.canRedo)
        assertFalse(history.state.canUndo)
        assertEquals(1L, (history.takeRedo() as EditCommand.AddFeature).objectId)
    }

    @Test
    fun rewriteRedoTopReplacesObjectIdAfterDeleteUndo() {
        val history = EditHistory()
        history.record(remove(7))
        history.takeUndo()

        // 撤销删除后，要素以新 OID（99）回来；重做要删的是 99
        history.rewriteRedoTop { command ->
            (command as EditCommand.DeleteFeature).copy(objectId = 99)
        }

        val redo = history.takeRedo() as EditCommand.DeleteFeature
        assertEquals(99L, redo.objectId)
    }

    @Test
    fun rewriteUndoTopReplacesObjectIdAfterAddRedo() {
        val history = EditHistory()
        history.record(add(7))
        history.takeUndo()
        history.takeRedo()

        // 重做新建后要素换了 OID，再撤销时删的是新 OID
        history.rewriteUndoTop { command ->
            (command as EditCommand.AddFeature).copy(objectId = 55)
        }

        val undo = history.takeUndo() as EditCommand.AddFeature
        assertEquals(55L, undo.objectId)
    }

    @Test
    fun rewriteOnEmptyStacksIsNoOp() {
        val history = EditHistory()

        history.rewriteRedoTop { it }
        history.rewriteUndoTop { it }

        assertFalse(history.state.canUndo)
        assertFalse(history.state.canRedo)
    }

    @Test
    fun clearDropsBothStacks() {
        val history = EditHistory()
        history.record(add(1))
        history.record(add(2))
        history.takeUndo()

        history.clear()

        assertEquals(HistoryState.EMPTY, history.state)
    }
}
