package com.fshake.mapboard.ui.map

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

/** 导入的界面状态：进度对话框与失败原因共用一条。 */
data class ImportUi(
    val running: Boolean = false,
    val step: UiText? = null,
    val error: String? = null,
)

/** 主地图的全部界面状态。 */
data class MapUiState(
    val loading: Boolean = true,
    val hasProject: Boolean = false,
    val packageName: String? = null,
    val layers: List<LayerEntry> = emptyList(),
    val groups: List<LayerGroup> = emptyList(),
    val grouped: Boolean = false,
    val selectedIndex: Int = -1,
    val snapshot: MapSnapshot = MapSnapshot(),
    val settings: MapSettings = MapSettings.DEFAULT,
    val selection: SelectionUi? = null,
    val import: ImportUi = ImportUi(),
    val message: UiText? = null,
    val error: String? = null,
    val unavailableNotice: UiText? = null,
)
