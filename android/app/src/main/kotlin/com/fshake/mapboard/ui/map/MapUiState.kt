package com.fshake.mapboard.ui.map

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

/** 主地图的全部界面状态。 */
data class MapUiState(
    val loading: Boolean = true,
    val hasProject: Boolean = false,
    val packageName: String? = null,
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
)
