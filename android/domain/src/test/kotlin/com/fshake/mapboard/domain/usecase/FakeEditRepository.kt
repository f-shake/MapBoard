package com.fshake.mapboard.domain.usecase

import com.fshake.mapboard.domain.attribute.AttributeDraft
import com.fshake.mapboard.domain.attribute.AttributeValue
import com.fshake.mapboard.domain.error.EditError
import com.fshake.mapboard.domain.model.AttributeTarget
import com.fshake.mapboard.domain.model.EditingState
import com.fshake.mapboard.domain.model.HistoryState
import com.fshake.mapboard.domain.model.LayerEntry
import com.fshake.mapboard.domain.model.LayerId
import com.fshake.mapboard.domain.repo.AttributeLoadResult
import com.fshake.mapboard.domain.repo.EditRepository
import com.fshake.mapboard.domain.repo.EditResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 编辑仓储的假实现：只记录调用、返回预设结果。
 *
 * 不做任何校验逻辑——那是 [EditRepository] 实现方（`:data`）的事，这里要验的是
 * 用例层“该不该调用、调用前有没有挡住”。
 */
class FakeEditRepository : EditRepository {

    override val state = MutableStateFlow(EditingState())

    override val history = MutableStateFlow(HistoryState())

    var result: EditResult = EditResult.Success

    var attributesResult: AttributeLoadResult = AttributeLoadResult.Loaded(emptyList())

    /** 可编辑判定：默认按可见性；测试可替换成“只允许 A”。 */
    var editablePredicate: (LayerEntry) -> Boolean = { it.visible }

    val editableLayersCalls = mutableListOf<List<LayerEntry>>()
    val startDrawCalls = mutableListOf<LayerId>()
    val startEditCalls = mutableListOf<Pair<LayerId, Long>>()
    val deleteCalls = mutableListOf<Pair<LayerId, Long>>()
    val saveAttributeCalls = mutableListOf<Pair<AttributeTarget, Map<String, AttributeValue>>>()
    var saveCalls = 0
    var cancelCalls = 0
    var undoDraftCalls = 0
    var redoDraftCalls = 0
    var deleteSelectedCalls = 0
    var addPartCalls = 0
    var undoCalls = 0
    var redoCalls = 0
    var clearHistoryCalls = 0
    var snapping: Boolean? = null

    override fun editableLayers(entries: List<LayerEntry>): List<LayerEntry> {
        editableLayersCalls += entries
        return entries.filter(editablePredicate)
    }

    override suspend fun startDraw(layerId: LayerId): EditResult {
        startDrawCalls += layerId
        return result
    }

    override suspend fun startEdit(layerId: LayerId, objectId: Long): EditResult {
        startEditCalls += layerId to objectId
        return result
    }

    override suspend fun save(): EditResult {
        saveCalls += 1
        return result
    }

    override fun cancel() {
        cancelCalls += 1
    }

    override fun undoDraft() {
        undoDraftCalls += 1
    }

    override fun redoDraft() {
        redoDraftCalls += 1
    }

    override fun deleteSelectedElement() {
        deleteSelectedCalls += 1
    }

    override fun addPart(): Boolean {
        addPartCalls += 1
        return true
    }

    override suspend fun deleteFeature(layerId: LayerId, objectId: Long): EditResult {
        deleteCalls += layerId to objectId
        return result
    }

    override suspend fun undo(): EditResult {
        undoCalls += 1
        return result
    }

    override suspend fun redo(): EditResult {
        redoCalls += 1
        return result
    }

    override suspend fun loadAttributes(target: AttributeTarget): AttributeLoadResult {
        return attributesResult
    }

    override suspend fun saveAttributes(
        target: AttributeTarget,
        values: Map<String, AttributeValue>,
    ): EditResult {
        saveAttributeCalls += target to values
        return result
    }

    override fun setSnappingEnabled(enabled: Boolean) {
        snapping = enabled
    }

    override fun clearHistory() {
        clearHistoryCalls += 1
    }

    companion object {
        fun failure(error: EditError): EditResult = EditResult.Failed(error)

        fun drafts(vararg drafts: AttributeDraft): AttributeLoadResult =
            AttributeLoadResult.Loaded(drafts.toList())
    }
}
