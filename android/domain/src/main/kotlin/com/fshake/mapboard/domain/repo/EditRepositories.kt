package com.fshake.mapboard.domain.repo

import com.fshake.mapboard.domain.attribute.AttributeDraft
import com.fshake.mapboard.domain.attribute.AttributeValue
import com.fshake.mapboard.domain.error.EditError
import com.fshake.mapboard.domain.model.AttributeTarget
import com.fshake.mapboard.domain.model.EditingState
import com.fshake.mapboard.domain.model.HistoryState
import com.fshake.mapboard.domain.model.LayerEntry
import com.fshake.mapboard.domain.model.LayerId
import kotlinx.coroutines.flow.StateFlow

/** 一次编辑类操作的结果：成功，或带文案的失败。 */
sealed interface EditResult {
    data object Success : EditResult

    data class Failed(val error: EditError) : EditResult
}

/** 读取某个要素（或当前会话要素）的属性草稿。 */
sealed interface AttributeLoadResult {
    data class Loaded(val drafts: List<AttributeDraft>) : AttributeLoadResult

    data class Failed(val error: EditError) : AttributeLoadResult
}

/**
 * 编辑仓储：几何编辑会话、要素写操作、属性读写、撤销重做。
 *
 * 与 [MapRepository] 分开的理由：写操作会改数据库（不可逆、需要历史），而地图仓储
 * 只负责“看”（视点、可见性、选中）。混在一个接口里会让只读消费方也被迫接受写能力。
 *
 * 线程口径与地图一致：实现方负责切主线程，调用方不直接碰 Esri。
 */
interface EditRepository {

    /** 当前编辑会话状态（界面据此显示编辑条）。 */
    val state: StateFlow<EditingState>

    /** 已落库操作的撤销/重做栈状态。 */
    val history: StateFlow<HistoryState>

    /** 列出可编辑的图层（可见 + `layers.json` 允许编辑 + 表可写），按工程顺序。 */
    fun editableLayers(entries: List<LayerEntry>): List<LayerEntry>

    suspend fun startDraw(layerId: LayerId): EditResult

    suspend fun startEdit(layerId: LayerId, objectId: Long): EditResult

    /** 校验几何并落库（新建走 `addFeature`，编辑走 `updateFeature`）。 */
    suspend fun save(): EditResult

    /** 丢弃草稿，不写库。 */
    fun cancel()

    /** 会话内撤销（未落库的几何操作）。 */
    fun undoDraft()

    /** 会话内重做。 */
    fun redoDraft()

    /** 删除编辑器里选中的节点/中点/部分。 */
    fun deleteSelectedElement()

    /** 在当前草图里开一个新部分；返回是否成功（点图层、未启动时返回 false）。 */
    fun addPart(): Boolean

    /** 删除一个已落库的要素（不进会话，直接写库并记历史）。 */
    suspend fun deleteFeature(layerId: LayerId, objectId: Long): EditResult

    /** 撤销最近一次已落库操作。 */
    suspend fun undo(): EditResult

    /** 重做最近一次被撤销的操作。 */
    suspend fun redo(): EditResult

    suspend fun loadAttributes(target: AttributeTarget): AttributeLoadResult

    suspend fun saveAttributes(
        target: AttributeTarget,
        values: Map<String, AttributeValue>,
    ): EditResult

    /** 设置吸附开关（写入设置后由界面调用；起会话时也会读一次）。 */
    fun setSnappingEnabled(enabled: Boolean)

    /** 换工程/导入后清空历史。 */
    fun clearHistory()
}
