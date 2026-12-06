package com.fshake.mapboard.data.map

import com.arcgismaps.data.Feature
import com.arcgismaps.data.FeatureTable
import com.arcgismaps.data.FieldType
import com.arcgismaps.geometry.Geometry
import com.arcgismaps.mapping.layers.FeatureLayer
import com.fshake.mapboard.domain.AppDispatchers
import com.fshake.mapboard.domain.attribute.AttributeDraft
import com.fshake.mapboard.domain.attribute.AttributeFieldResolver
import com.fshake.mapboard.domain.attribute.AttributeValue
import com.fshake.mapboard.domain.error.EditError
import com.fshake.mapboard.domain.model.AttributeTarget
import com.fshake.mapboard.domain.model.EditCommand
import com.fshake.mapboard.domain.model.EditHistory
import com.fshake.mapboard.domain.model.EditMode
import com.fshake.mapboard.domain.model.EditingState
import com.fshake.mapboard.domain.model.HistoryState
import com.fshake.mapboard.domain.model.LayerEntry
import com.fshake.mapboard.domain.model.LayerId
import com.fshake.mapboard.domain.repo.AttributeLoadResult
import com.fshake.mapboard.domain.repo.EditRepository
import com.fshake.mapboard.domain.repo.EditResult
import java.time.LocalDateTime
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * 编辑仓储实现：把“会话动作 + 写库 + 历史”编排起来。
 *
 * 分工：几何编辑的实时状态与编辑器操作在 [GeometryEditSession]；这里负责**落库**与
 * **撤销/重做**——因为落库要处理时间字段、OID 分配与历史命令，都是“写一次数据库”的事。
 *
 * 时间字段口径与桌面端一致：新建补 `CrtTime`（已有值不覆盖），更新覆盖 `MdfTime`。
 */
@Singleton
class EditRepositoryImpl @Inject constructor(
    private val runtime: MapRuntime,
    private val dispatchers: AppDispatchers,
) : EditRepository {

    private val editHistory = EditHistory()

    private val mutableHistory = MutableStateFlow(HistoryState.EMPTY)

    override val history: StateFlow<HistoryState> = mutableHistory.asStateFlow()

    override val state: StateFlow<EditingState> get() = runtime.editing

    override fun editableLayers(entries: List<LayerEntry>): List<LayerEntry> = entries.filter { entry ->
        entry.visible &&
            entry.info.interaction.canEdit &&
            runtime.tableFor(entry.id)?.isEditable == true
    }

    override suspend fun startDraw(layerId: LayerId): EditResult = withContext(dispatchers.main) {
        if (runtime.editing.value.active) {
            return@withContext EditResult.Failed(EditError.AlreadyEditing)
        }
        if (!runtime.hasEditor()) {
            return@withContext EditResult.Failed(EditError.EditorUnavailable)
        }
        if (runtime.startCreate(layerId)) {
            EditResult.Success
        } else {
            EditResult.Failed(EditError.NotEditable(displayName(layerId)))
        }
    }

    override suspend fun startEdit(layerId: LayerId, objectId: Long): EditResult =
        withContext(dispatchers.main) {
            if (runtime.editing.value.active) {
                return@withContext EditResult.Failed(EditError.AlreadyEditing)
            }
            if (!runtime.hasEditor()) {
                return@withContext EditResult.Failed(EditError.EditorUnavailable)
            }
            if (runtime.startEdit(layerId, objectId)) {
                EditResult.Success
            } else {
                EditResult.Failed(EditError.FeatureGone)
            }
        }

    override suspend fun save(): EditResult = withContext(dispatchers.main) {
        val editing = runtime.editing.value
        if (!editing.active) {
            return@withContext EditResult.Failed(EditError.SaveFailed("没有正在编辑的内容"))
        }
        runtime.sessionValidationError()?.let { error ->
            return@withContext EditResult.Failed(error)
        }
        val layer = runtime.sessionLayer()
            ?: return@withContext EditResult.Failed(EditError.TableMissing(editing.layerName.orEmpty()))
        val feature = runtime.sessionFeature()
            ?: return@withContext EditResult.Failed(EditError.FeatureGone)
        val table = layer.featureTable
            ?: return@withContext EditResult.Failed(EditError.TableMissing(editing.layerName.orEmpty()))
        val mode = editing.mode
        val layerId = LayerId(layer.id ?: editing.layerId?.value.orEmpty())
        val beforeJson = runtime.sessionInitialGeometryJson()
        val geometry = runtime.sessionFinish()
            ?: return@withContext EditResult.Failed(EditError.GeometryInvalid(1))

        try {
            feature.geometry = geometry
            if (mode == EditMode.CREATING) {
                applyTime(feature, table, creating = true)
                table.addFeature(feature).getOrThrow()
                record(
                    EditCommand.AddFeature(
                        layerId = layerId,
                        objectId = objectIdOf(feature, table) ?: 0L,
                        attributes = snapshotAttributes(feature),
                        geometryJson = geometry.toJson(),
                    ),
                )
            } else {
                applyTime(feature, table, creating = false)
                table.updateFeature(feature).getOrThrow()
                if (beforeJson != null) {
                    record(
                        EditCommand.UpdateGeometry(
                            layerId = layerId,
                            objectId = objectIdOf(feature, table) ?: 0L,
                            beforeJson = beforeJson,
                            afterJson = geometry.toJson(),
                        ),
                    )
                }
            }
            runtime.clearSelection()
            // 写库成功才清会话：失败时 catch 里会用同一份上下文把会话还回去
            runtime.sessionClear()
            EditResult.Success
        } catch (e: Exception) {
            Timber.w(e, "编辑保存失败，会话已恢复：用户可修正后重试")
            // 保存失败时会话还没清（只有保存成功才会 sessionClear()），这里是把它恢复成
            // 可继续编辑的状态：几何原样塞回编辑器并恢复编辑态，否则这次画的内容就随错误提示
            // 一起消失了（计划 V17 要求的“可重试”）
            runtime.sessionResume(geometry)
            EditResult.Failed(EditError.SaveFailed(e.message ?: "写库失败"))
        }
    }

    override fun cancel() {
        runtime.sessionCancel()
    }

    override fun undoDraft() {
        runtime.sessionUndo()
    }

    override fun redoDraft() {
        runtime.sessionRedo()
    }

    override fun deleteSelectedElement() {
        runtime.sessionDeleteSelected()
    }

    override fun addPart(): Boolean = runtime.sessionAddPart()

    override suspend fun deleteFeature(layerId: LayerId, objectId: Long): EditResult =
        withContext(dispatchers.main) {
            val layer = runtime.layerFor(layerId)
                ?: return@withContext EditResult.Failed(EditError.TableMissing(layerId.value))
            val table = layer.featureTable
                ?: return@withContext EditResult.Failed(EditError.TableMissing(layerId.value))
            val feature = runtime.queryFeature(layer, objectId)
                ?: return@withContext EditResult.Failed(EditError.FeatureGone)
            val geometry = feature.geometry
                ?: return@withContext EditResult.Failed(EditError.FeatureGone)
            val attributes = snapshotAttributes(feature)
            try {
                table.deleteFeature(feature).getOrThrow()
                runtime.clearSelection()
                record(
                    EditCommand.DeleteFeature(
                        layerId = layerId,
                        objectId = objectId,
                        attributes = attributes,
                        geometryJson = geometry.toJson(),
                    ),
                )
                EditResult.Success
            } catch (e: Exception) {
                Timber.w(e, "删除要素失败")
                EditResult.Failed(EditError.DeleteFailed(e.message ?: "写库失败"))
            }
        }

    override suspend fun undo(): EditResult = withContext(dispatchers.main) {
        val command = editHistory.takeUndo() ?: return@withContext EditResult.Success
        publishHistory()
        try {
            val newObjectId = applyInverse(command)
            if (newObjectId != null) {
                // 撤销“删除”是把要素以新 OID 加回来的，重做时要删的是这一条
                editHistory.rewriteRedoTop { rewriteObjectId(it, newObjectId) }
                publishHistory()
            }
            runtime.clearSelection()
            EditResult.Success
        } catch (e: Exception) {
            editHistory.restoreUndo(command)
            publishHistory()
            Timber.w(e, "撤销失败")
            EditResult.Failed(EditError.UndoFailed(e.message ?: "写库失败"))
        }
    }

    override suspend fun redo(): EditResult = withContext(dispatchers.main) {
        val command = editHistory.takeRedo() ?: return@withContext EditResult.Success
        publishHistory()
        try {
            val newObjectId = applyForward(command)
            if (newObjectId != null) {
                editHistory.rewriteUndoTop { rewriteObjectId(it, newObjectId) }
                publishHistory()
            }
            runtime.clearSelection()
            EditResult.Success
        } catch (e: Exception) {
            editHistory.restoreRedo(command)
            publishHistory()
            Timber.w(e, "重做失败")
            EditResult.Failed(EditError.RedoFailed(e.message ?: "写库失败"))
        }
    }

    override suspend fun loadAttributes(target: AttributeTarget): AttributeLoadResult =
        withContext(dispatchers.main) {
            val layerId: LayerId
            val feature: Feature
            when (target) {
                AttributeTarget.CurrentSession -> {
                    layerId = runtime.editing.value.layerId
                        ?: return@withContext AttributeLoadResult.Failed(EditError.FeatureGone)
                    feature = runtime.sessionFeature()
                        ?: return@withContext AttributeLoadResult.Failed(EditError.FeatureGone)
                }

                is AttributeTarget.Feature -> {
                    val layer = runtime.layerFor(target.layerId)
                        ?: return@withContext AttributeLoadResult.Failed(
                            EditError.TableMissing(target.layerId.value),
                        )
                    layerId = target.layerId
                    feature = runtime.queryFeature(layer, target.objectId)
                        ?: return@withContext AttributeLoadResult.Failed(EditError.FeatureGone)
                }
            }
            val entry = runtime.entries()[layerId.value]
                ?: return@withContext AttributeLoadResult.Failed(EditError.TableMissing(layerId.value))
            val fields = AttributeFieldResolver.resolve(
                entry.info.fields,
                runtime.tableFields(layerId).orEmpty(),
            )
            AttributeLoadResult.Loaded(
                fields.map { field ->
                    AttributeDraft.from(
                        name = field.name,
                        displayName = field.displayName,
                        type = field.type,
                        value = EsriAttributeMapper.toDomain(feature.attributes[field.name]),
                    )
                },
            )
        }

    override suspend fun saveAttributes(
        target: AttributeTarget,
        values: Map<String, AttributeValue>,
    ): EditResult = withContext(dispatchers.main) {
        when (target) {
            // 会话内只改内存里的要素：随“保存”一起落库，此时不该单独记一条历史
            AttributeTarget.CurrentSession -> {
                val feature = runtime.sessionFeature()
                    ?: return@withContext EditResult.Failed(EditError.FeatureGone)
                applyAttributeValues(feature, values)
                EditResult.Success
            }

            is AttributeTarget.Feature -> {
                val layer = runtime.layerFor(target.layerId)
                    ?: return@withContext EditResult.Failed(EditError.TableMissing(target.layerId.value))
                val table = layer.featureTable
                    ?: return@withContext EditResult.Failed(EditError.TableMissing(target.layerId.value))
                val feature = runtime.queryFeature(layer, target.objectId)
                    ?: return@withContext EditResult.Failed(EditError.FeatureGone)
                val before = values.keys.associateWith { name ->
                    EsriAttributeMapper.toDomain(feature.attributes[name])
                }
                applyAttributeValues(feature, values)
                applyTime(feature, table, creating = false)
                try {
                    table.updateFeature(feature).getOrThrow()
                } catch (e: Exception) {
                    Timber.w(e, "保存属性失败")
                    return@withContext EditResult.Failed(EditError.SaveFailed(e.message ?: "写库失败"))
                }
                record(
                    EditCommand.UpdateAttributes(
                        layerId = target.layerId,
                        objectId = target.objectId,
                        before = before,
                        after = values,
                    ),
                )
                EditResult.Success
            }
        }
    }

    override fun setSnappingEnabled(enabled: Boolean) {
        runtime.setSnappingEnabled(enabled)
    }

    override fun clearHistory() {
        editHistory.clear()
        publishHistory()
    }

    // ---- 内部 ----

    private fun displayName(layerId: LayerId): String =
        runtime.entries()[layerId.value]?.displayName ?: layerId.value

    private fun record(command: EditCommand) {
        editHistory.record(command)
        publishHistory()
    }

    private fun publishHistory() {
        mutableHistory.value = editHistory.state
    }

    /** 撤销：把命令反过来执行。返回值非 null 表示要素换了 OID（撤销“删除”的情况）。 */
    private suspend fun applyInverse(command: EditCommand): Long? = when (command) {
        is EditCommand.AddFeature -> {
            deleteById(command.layerId, command.objectId)
            null
        }

        is EditCommand.UpdateGeometry -> {
            writeGeometry(command.layerId, command.objectId, command.beforeJson)
            null
        }

        is EditCommand.UpdateAttributes -> {
            writeAttributes(command.layerId, command.objectId, command.before)
            null
        }

        is EditCommand.DeleteFeature -> reAdd(
            layerId = command.layerId,
            attributes = command.attributes,
            geometryJson = command.geometryJson,
        )
    }

    /** 重做：正向再执行一次。 */
    private suspend fun applyForward(command: EditCommand): Long? = when (command) {
        is EditCommand.AddFeature -> reAdd(
            layerId = command.layerId,
            attributes = command.attributes,
            geometryJson = command.geometryJson,
        )

        is EditCommand.UpdateGeometry -> {
            writeGeometry(command.layerId, command.objectId, command.afterJson)
            null
        }

        is EditCommand.UpdateAttributes -> {
            writeAttributes(command.layerId, command.objectId, command.after)
            null
        }

        is EditCommand.DeleteFeature -> {
            deleteById(command.layerId, command.objectId)
            null
        }
    }

    private suspend fun deleteById(layerId: LayerId, objectId: Long) {
        val layer = requireLayer(layerId)
        val table = requireTable(layer)
        val feature = runtime.queryFeature(layer, objectId) ?: error("要素已不存在")
        table.deleteFeature(feature).getOrThrow()
    }

    private suspend fun writeGeometry(layerId: LayerId, objectId: Long, json: String) {
        val layer = requireLayer(layerId)
        val table = requireTable(layer)
        val feature = runtime.queryFeature(layer, objectId) ?: error("要素已不存在")
        feature.geometry = Geometry.fromJsonOrNull(json) ?: error("几何无法解析")
        applyTime(feature, table, creating = false)
        table.updateFeature(feature).getOrThrow()
    }

    private suspend fun writeAttributes(
        layerId: LayerId,
        objectId: Long,
        values: Map<String, AttributeValue?>,
    ) {
        val layer = requireLayer(layerId)
        val table = requireTable(layer)
        val feature = runtime.queryFeature(layer, objectId) ?: error("要素已不存在")
        values.forEach { (name, value) ->
            val field = table.getField(name) ?: return@forEach
            feature.attributes[name] = EsriAttributeMapper.toEsri(
                value ?: AttributeValue.Null,
                field.fieldType,
            )
        }
        applyTime(feature, table, creating = false)
        table.updateFeature(feature).getOrThrow()
    }

    private suspend fun reAdd(
        layerId: LayerId,
        attributes: Map<String, AttributeValue>,
        geometryJson: String,
    ): Long {
        val layer = requireLayer(layerId)
        val table = requireTable(layer)
        val geometry = Geometry.fromJsonOrNull(geometryJson) ?: error("几何无法解析")
        val feature = table.createFeature()
        feature.geometry = geometry
        applyAttributeValues(feature, attributes)
        applyTime(feature, table, creating = true)
        table.addFeature(feature).getOrThrow()
        return objectIdOf(feature, table)
            ?: error("新增后拿不到对象 ID")
    }

    private fun requireLayer(layerId: LayerId): FeatureLayer =
        runtime.layerFor(layerId) ?: error("图层已不存在")

    private fun requireTable(layer: FeatureLayer): FeatureTable =
        layer.featureTable ?: error("图层没有可用的表")

    private fun applyAttributeValues(feature: Feature, values: Map<String, AttributeValue>) {
        val table = feature.featureTable ?: return
        values.forEach { (name, value) ->
            val field = table.getField(name) ?: return@forEach
            feature.attributes[name] = EsriAttributeMapper.toEsri(value, field.fieldType)
        }
    }

    /**
     * 维护创建/修改时间。
     *
     * 只在字段存在时写；`CrtTime` 已有值就不覆盖（从别的源导入的要素保留原始创建时间），
     * `MdfTime` 每次写库都覆盖——与桌面端 `MapLayerInfo` 的行为一致。
     */
    private fun applyTime(feature: Feature, table: FeatureTable, creating: Boolean) {
        val name = if (creating) {
            com.fshake.mapboard.domain.attribute.AttributeRules.CREATE_TIME_FIELD
        } else {
            com.fshake.mapboard.domain.attribute.AttributeRules.MODIFIED_TIME_FIELD
        }
        val field = table.getField(name) ?: return
        // 字段类型决定写法：样本库里 CrtTime 是 Text，写日期对象会报
        // “Geodatabase data type mismatch”（2026-12-06 实测）；Text 就写成同样的文本形态，
        // 其余不兼容的类型（整型、布尔等）才跳过。
        if (!EsriAttributeMapper.isTemporalOrText(field.fieldType)) {
            return
        }
        if (creating && feature.attributes[name] != null) {
            return
        }
        feature.attributes[name] = EsriAttributeMapper.toEsri(
            AttributeValue.DateTime(LocalDateTime.now()),
            field.fieldType,
        )
    }

    /** 已落库的要素属性快照（只取可写字段、跳过空值），用于“删除后撤销”时原样加回。 */
    private fun snapshotAttributes(feature: Feature): Map<String, AttributeValue> {
        val table = feature.featureTable ?: return emptyMap()
        return table.fields
            .filter { EsriAttributeMapper.isWritableFieldType(it.fieldType) }
            .mapNotNull { field ->
                feature.attributes[field.name]?.let { raw ->
                    field.name to EsriAttributeMapper.toDomain(raw)
                }
            }
            .toMap()
    }

    private fun objectIdOf(feature: Feature, table: FeatureTable): Long? {
        val oidField = table.fields.firstOrNull { it.fieldType == FieldType.Oid } ?: return null
        return (feature.attributes[oidField.name] as? Number)?.toLong()
    }

    private fun rewriteObjectId(command: EditCommand, objectId: Long): EditCommand = when (command) {
        is EditCommand.AddFeature -> command.copy(objectId = objectId)
        is EditCommand.UpdateGeometry -> command.copy(objectId = objectId)
        is EditCommand.UpdateAttributes -> command.copy(objectId = objectId)
        is EditCommand.DeleteFeature -> command.copy(objectId = objectId)
    }
}
