package com.fshake.mapboard.ui.map

import com.fshake.mapboard.domain.attribute.AttributeDraft
import com.fshake.mapboard.domain.model.AttributeField
import com.fshake.mapboard.domain.model.AttributeTarget
import com.fshake.mapboard.domain.model.EditingState
import com.fshake.mapboard.domain.model.ImportStage
import com.fshake.mapboard.domain.model.LayerEntry
import com.fshake.mapboard.domain.model.LayerGroup
import com.fshake.mapboard.domain.model.MapSettings
import com.fshake.mapboard.domain.model.MapSnapshot
import com.fshake.mapboard.ui.UiText

/** 选中要素的摘要卡内容（已格式化）。 */
data class SelectionUi(
    val title: String,
    val details: List<Pair<String, String>>,
    val layerId: String,
    val objectId: Long,
)

/**
 * 导入的界面状态：进度对话框与失败原因共用一条。
 *
 * [doneBytes]/[totalBytes] 直接放字节数，格式化交给对话框（用同一个 formatBytes），
 * [totalBytes] 为 0 表示不确定进度（SAF 的 uri 常常查不到大小）。
 * [stage] 保留领域枚举而不是解析好的文案：界面要知道“这一段有没有字节口径”，
 * 也要在换阶段时换文案，两件事都得看枚举本身。
 */
data class ImportUi(
    val running: Boolean = false,
    val stage: ImportStage? = null,
    val doneBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val error: String? = null,
) {
    /**
     * 0..1；null 表示这一段没有确定进度。
     *
     * 只有 [ImportStage.hasByteProgress] 为真的阶段（复制、解包）才画确定进度条：
     * 其余阶段拿不出独立口径，硬画会看到进度条从 100% 掉回 0%。
     * 复制与解包之间本来就会各走一遍 0→100%，那是两段而不是一条总进度，
     * 所以对话框同时显示阶段名，别让用户把它读成总进度。
     */
    val fraction: Float?
        get() = if (stage?.hasByteProgress == true && totalBytes > 0) {
            (doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
        } else {
            null
        }
}

/**
 * 属性抽屉的界面状态。
 *
 * [target] 决定保存往哪写：会话内（新建/编辑中的要素）只改内存，随“保存”一起落库；
 * 表内已有要素当场 `updateFeature` 并进撤销历史。
 */
data class AttributeEditorUi(
    val target: AttributeTarget,
    val drafts: List<AttributeDraft>,
    val title: String,
    val saving: Boolean = false,
    /** 抽屉自己的提示（保存失败等）；主界面的 Snackbar 会被抽屉盖住。 */
    val message: UiText? = null,
    /** 同一条提示重复出现时也要触发一次。 */
    val messageToken: Long = 0L,
)

/** Snackbar 上的撤销/重做提示；[token] 让同一条提示重复出现时也能触发一次。 */
data class UndoHint(val message: UiText, val action: UndoAction, val token: Long)

/**
 * 查询要素的条件抽屉。
 *
 * 只放“正在给谁查 + 有哪些字段可选”：条件本身留在 `QuerySheet` 的临时状态里，应用之后
 * 交给属性表抽屉（结果清单就是它），所以这里不需要分页与结果。
 */
data class QueryUi(
    val layerId: String,
    val layerName: String,
    val fields: List<AttributeField> = emptyList(),
    val loading: Boolean = true,
)

enum class UndoAction { UNDO, REDO }

/** 主地图的全部界面状态。 */
data class MapUiState(
    val loading: Boolean = true,
    val layers: List<LayerEntry> = emptyList(),
    val groups: List<LayerGroup> = emptyList(),
    // 默认按分组：平板上一个工程动辄十几二十层，按图层平铺要滚很久（用户 2026-12-05 要求）
    val grouped: Boolean = true,
    val selectedIndex: Int = -1,
    val snapshot: MapSnapshot = MapSnapshot(),
    val settings: MapSettings = MapSettings.DEFAULT,
    val selection: SelectionUi? = null,
    val import: ImportUi = ImportUi(),
    val message: UiText? = null,
    val error: String? = null,
    val unavailableNotice: UiText? = null,
    val editing: EditingState = EditingState(),
    val attributeEditor: AttributeEditorUi? = null,
    val undoHint: UndoHint? = null,
    /** 查询要素的条件抽屉；null = 没在查。 */
    val query: QueryUi? = null,
    /**
     * 查询请求本身失败了（不是“没有命中”）。
     *
     * 界面据此弹一条带“重试”的提示：条件写错与库出错必须分开，后者重试才有意义。
     */
    val queryFailed: Boolean = false,
)
