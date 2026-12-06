package com.fshake.mapboard.domain.usecase

import com.fshake.mapboard.domain.attribute.AttributeDraft
import com.fshake.mapboard.domain.attribute.AttributeValue
import com.fshake.mapboard.domain.error.EditError
import com.fshake.mapboard.domain.model.AttributeTarget
import com.fshake.mapboard.domain.model.LayerEntry
import com.fshake.mapboard.domain.model.LayerId
import com.fshake.mapboard.domain.model.ProjectState
import com.fshake.mapboard.domain.repo.AttributeLoadResult
import com.fshake.mapboard.domain.repo.EditRepository
import com.fshake.mapboard.domain.repo.EditResult

/**
 * 列出可编辑图层。
 *
 * 判定要三条同时成立：可见（看不见的图层画不了）、`layers.json` 的 `interaction.canEdit`
 * 没关、表本身可写（换包后可能遇到只读表）。前两条在领域层能判，第三条只有 `:data` 知道，
 * 所以整个筛选交给仓储，用例只做转手。
 */
class EditableLayersUseCase(private val editRepository: EditRepository) {
    fun run(state: ProjectState): List<LayerEntry> = editRepository.editableLayers(state.layers)
}

/**
 * 开始绘制。
 *
 * 领域层先挡两道（图层在不在、允不允许编辑），失败就不必进到 SDK——
 * 否则错误会以 Esri 异常的形式冒出来，文案也不可控。
 */
class StartDrawUseCase(private val editRepository: EditRepository) {
    suspend fun run(state: ProjectState, layerId: LayerId): EditResult {
        val entry = state.layers.firstOrNull { it.id == layerId }
            ?: return EditResult.Failed(EditError.TableMissing(layerId.value))
        if (!entry.info.interaction.canEdit) {
            return EditResult.Failed(EditError.NotEditable(entry.displayName))
        }
        return editRepository.startDraw(layerId)
    }
}

/** 开始编辑已有要素的几何（选中卡片上的“编辑”）。 */
class StartEditGeometryUseCase(private val editRepository: EditRepository) {
    suspend fun run(state: ProjectState, layerId: LayerId, objectId: Long): EditResult {
        val entry = state.layers.firstOrNull { it.id == layerId }
            ?: return EditResult.Failed(EditError.TableMissing(layerId.value))
        if (!entry.info.interaction.canEdit) {
            return EditResult.Failed(EditError.NotEditable(entry.displayName))
        }
        return editRepository.startEdit(layerId, objectId)
    }
}

/** 保存当前会话（几何校验在 `:data` 里做，因为它要看 SDK 里的实时几何）。 */
class SaveEditUseCase(private val editRepository: EditRepository) {
    suspend fun run(): EditResult = editRepository.save()
}

/** 取消当前会话。同步方法：它只是让编辑器停下并清状态，没有 IO。 */
class CancelEditUseCase(private val editRepository: EditRepository) {
    fun run() = editRepository.cancel()
}

/** 删除一个已落库的要素（不进编辑会话）。 */
class DeleteFeatureUseCase(private val editRepository: EditRepository) {
    suspend fun run(state: ProjectState, layerId: LayerId, objectId: Long): EditResult {
        val entry = state.layers.firstOrNull { it.id == layerId }
            ?: return EditResult.Failed(EditError.FeatureGone)
        if (!entry.info.interaction.canEdit) {
            return EditResult.Failed(EditError.NotEditable(entry.displayName))
        }
        return editRepository.deleteFeature(layerId, objectId)
    }
}

/** 读取属性草稿（会话内要素或表内要素）。 */
class LoadAttributesUseCase(private val editRepository: EditRepository) {
    suspend fun run(target: AttributeTarget): AttributeLoadResult =
        editRepository.loadAttributes(target)
}

/**
 * 保存属性。
 *
 * 保存前**逐行重新解析**：界面上的 `error` 只是“边输边校验”的结果，用户可能在错误状态
 * 下直接点保存；这里再挡一次，保证“点保存能成功”就等于“每一行的文本都是合法值”。
 * 只读字段不参与写入（它们由系统维护）。
 */
class SaveAttributesUseCase(private val editRepository: EditRepository) {
    suspend fun run(target: AttributeTarget, drafts: List<AttributeDraft>): EditResult {
        val values = LinkedHashMap<String, AttributeValue>(drafts.size)
        for (draft in drafts) {
            if (!draft.editable) {
                continue
            }
            val value = draft.value()
                ?: return EditResult.Failed(
                    EditError.AttributeInvalid(draft.displayName, draft.error ?: "值不合法"),
                )
            values[draft.name] = value
        }
        if (values.isEmpty()) {
            // 没有可编辑字段，或全被跳过了：不写库，直接算成功
            return EditResult.Success
        }
        return editRepository.saveAttributes(target, values)
    }
}

/** 撤销最近一次已落库操作。 */
class UndoEditUseCase(private val editRepository: EditRepository) {
    suspend fun run(): EditResult = editRepository.undo()
}

/** 重做最近一次被撤销的操作。 */
class RedoEditUseCase(private val editRepository: EditRepository) {
    suspend fun run(): EditResult = editRepository.redo()
}
