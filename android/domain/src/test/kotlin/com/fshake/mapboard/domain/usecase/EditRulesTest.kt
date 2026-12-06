package com.fshake.mapboard.domain.usecase

import com.fshake.mapboard.contract.layers.LayerInfo
import com.fshake.mapboard.contract.layers.LayerInteraction
import com.fshake.mapboard.domain.attribute.AttributeDraft
import com.fshake.mapboard.domain.attribute.AttributeValue
import com.fshake.mapboard.domain.error.EditError
import com.fshake.mapboard.domain.model.AttributeFieldType
import com.fshake.mapboard.domain.model.AttributeTarget
import com.fshake.mapboard.domain.model.LayerEntry
import com.fshake.mapboard.domain.model.LayerId
import com.fshake.mapboard.domain.model.ProjectState
import com.fshake.mapboard.domain.repo.EditResult
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 编辑用例的守则：该拦的拦住、该转手的转手。
 *
 * 用例层不做实现细节（那几个在 `:data` 里验），这里只保证“进 SDK 之前”的判断没错，
 * 错误文案也可控。
 */
class EditRulesTest {

    private val repo = FakeEditRepository()

    private fun entry(id: String, visible: Boolean = true, canEdit: Boolean = true) = LayerEntry(
        id = LayerId(id),
        info = LayerInfo(
            sourceName = id,
            name = id,
            interaction = LayerInteraction(canEdit = canEdit),
        ),
        visible = visible,
    )

    private fun state(vararg entries: LayerEntry) = ProjectState(
        packageName = "pack",
        layers = entries.toList(),
        source = com.fshake.mapboard.domain.model.ProjectSource.Restored,
    )

    private fun textDraft(name: String = "名称", text: String = "") = AttributeDraft(
        name = name,
        displayName = name,
        type = AttributeFieldType.TEXT,
        text = text,
        editable = true,
    )

    @Test
    fun editableLayersDelegatesToRepository() {
        val useCase = EditableLayersUseCase(repo)
        repo.editablePredicate = { it.visible }
        val all = state(entry("A"), entry("B", visible = false))

        val result = useCase.run(all)

        assertEquals(listOf("A"), result.map { it.id.value })
        assertEquals(1, repo.editableLayersCalls.size)
    }

    @Test
    fun drawOnUnknownLayerFailsWithoutTouchingRepository() = runBlocking {
        val result = StartDrawUseCase(repo).run(state(entry("A")), LayerId("X"))

        assertEquals(EditResult.Failed(EditError.TableMissing("X")), result)
        assertTrue(repo.startDrawCalls.isEmpty())
    }

    @Test
    fun drawOnReadOnlyLayerFailsWithoutTouchingRepository() = runBlocking {
        val result = StartDrawUseCase(repo).run(state(entry("A", canEdit = false)), LayerId("A"))

        assertEquals(EditResult.Failed(EditError.NotEditable("A")), result)
        assertTrue(repo.startDrawCalls.isEmpty())
    }

    @Test
    fun drawDelegatesWhenLayerIsEditable() = runBlocking {
        val result = StartDrawUseCase(repo).run(state(entry("A")), LayerId("A"))

        assertEquals(EditResult.Success, result)
        assertEquals(listOf(LayerId("A")), repo.startDrawCalls)
    }

    @Test
    fun editGeometryRejectsReadOnlyLayer() = runBlocking {
        val result = StartEditGeometryUseCase(repo)
            .run(state(entry("A", canEdit = false)), LayerId("A"), 9L)

        assertEquals(EditResult.Failed(EditError.NotEditable("A")), result)
        assertTrue(repo.startEditCalls.isEmpty())
    }

    @Test
    fun editGeometryDelegatesWithObjectId() = runBlocking {
        val result = StartEditGeometryUseCase(repo).run(state(entry("A")), LayerId("A"), 9L)

        assertEquals(EditResult.Success, result)
        assertEquals(listOf(LayerId("A") to 9L), repo.startEditCalls)
    }

    @Test
    fun deleteOnMissingLayerReportsFeatureGone() = runBlocking {
        val result = DeleteFeatureUseCase(repo).run(state(), LayerId("A"), 1L)

        assertEquals(EditResult.Failed(EditError.FeatureGone), result)
        assertTrue(repo.deleteCalls.isEmpty())
    }

    @Test
    fun deleteOnReadOnlyLayerIsRejected() = runBlocking {
        val result = DeleteFeatureUseCase(repo).run(state(entry("A", canEdit = false)), LayerId("A"), 1L)

        assertEquals(EditResult.Failed(EditError.NotEditable("A")), result)
        assertTrue(repo.deleteCalls.isEmpty())
    }

    @Test
    fun deleteDelegatesAndReturnsRepositoryFailure() = runBlocking {
        repo.result = EditResult.Failed(EditError.DeleteFailed("数据库忙"))

        val result = DeleteFeatureUseCase(repo).run(state(entry("A")), LayerId("A"), 3L)

        assertEquals(EditResult.Failed(EditError.DeleteFailed("数据库忙")), result)
        assertEquals(listOf(LayerId("A") to 3L), repo.deleteCalls)
    }

    @Test
    fun saveAttributesStopsOnInvalidRow() = runBlocking {
        val invalid = AttributeDraft(
            name = "数量",
            displayName = "数量",
            type = AttributeFieldType.INTEGER,
            text = "abc",
            editable = true,
            error = "请输入整数",
        )

        val result = SaveAttributesUseCase(repo)
            .run(AttributeTarget.Feature(LayerId("A"), 1L), listOf(textDraft(), invalid))

        assertEquals(EditResult.Failed(EditError.AttributeInvalid("数量", "请输入整数")), result)
        assertTrue(repo.saveAttributeCalls.isEmpty())
    }

    @Test
    fun saveAttributesSkipsReadOnlyRows() = runBlocking {
        val readOnly = AttributeDraft(
            name = "CrtTime",
            displayName = "CrtTime",
            type = AttributeFieldType.DATE_TIME,
            text = "2026-12-06 08:00:00",
            editable = false,
        )

        val result = SaveAttributesUseCase(repo)
            .run(AttributeTarget.Feature(LayerId("A"), 1L), listOf(readOnly, textDraft(text = "新名字")))

        assertEquals(EditResult.Success, result)
        val (target, values) = repo.saveAttributeCalls.single()
        assertEquals(AttributeTarget.Feature(LayerId("A"), 1L), target)
        assertEquals(mapOf("名称" to AttributeValue.Text("新名字")), values)
    }

    @Test
    fun saveAttributesWithNoEditableRowsSucceedsWithoutWriting() = runBlocking {
        val readOnly = AttributeDraft(
            name = "OBJECTID",
            displayName = "OBJECTID",
            type = AttributeFieldType.OBJECT_ID,
            text = "42",
            editable = false,
        )

        val result = SaveAttributesUseCase(repo)
            .run(AttributeTarget.CurrentSession, listOf(readOnly))

        assertEquals(EditResult.Success, result)
        assertTrue(repo.saveAttributeCalls.isEmpty())
    }

    @Test
    fun saveDelegatesToRepository() = runBlocking {
        repo.result = EditResult.Failed(EditError.SaveFailed("磁盘满"))

        val result = SaveEditUseCase(repo).run()

        assertEquals(EditResult.Failed(EditError.SaveFailed("磁盘满")), result)
        assertEquals(1, repo.saveCalls)
    }

    @Test
    fun cancelDoesNotTouchDatabase() {
        CancelEditUseCase(repo).run()

        assertEquals(1, repo.cancelCalls)
        assertEquals(0, repo.saveCalls)
    }

    @Test
    fun undoAndRedoDelegate() = runBlocking {
        UndoEditUseCase(repo).run()
        RedoEditUseCase(repo).run()

        assertEquals(1, repo.undoCalls)
        assertEquals(1, repo.redoCalls)
    }
}
