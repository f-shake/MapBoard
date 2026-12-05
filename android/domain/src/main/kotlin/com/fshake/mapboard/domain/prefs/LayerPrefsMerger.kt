package com.fshake.mapboard.domain.prefs

import com.fshake.mapboard.contract.layers.LayerInfo
import com.fshake.mapboard.contract.layers.MapViewExtent
import com.fshake.mapboard.domain.model.LayerEntry
import com.fshake.mapboard.domain.model.LayerId

/**
 * 把偏好与 `layers.json` 合并成界面用的图层列表，以及反向把界面状态收成偏好。
 *
 * 三条规则来自架构 §5.5：
 * 1. **播种**：某个 `SourceName` 第一次出现时，可见性取 `layers.json` 的 `LayerVisible`；
 * 2. **本地优先**：之后本地值覆盖新包里的值；
 * 3. **保留**：工程里已经没有的键继续留在文件里，不清洗。
 */
object LayerPrefsMerger {

    /**
     * 合并。缺 `SourceName` 的图层（解码阶段已判坏的）直接跳过——
     * 调用方用“返回条数 < 输入条数”判断有图层被丢弃。
     */
    fun merge(layers: List<LayerInfo>, prefs: LayerPrefs): List<LayerEntry> = layers.mapNotNull { info ->
        val id = info.sourceName?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        LayerEntry(
            id = LayerId(id),
            info = info,
            visible = prefs.layers[id] ?: info.layerVisible,
        )
    }

    /**
     * 上次选中的图层序号：先按 id 找（换包后更可靠），再按序号，最后才用新包里的值。
     * 全部越界时返回 -1（不选中）。
     */
    fun resolveSelectedIndex(
        layers: List<LayerEntry>,
        prefs: LayerPrefs,
        jsonSelectedIndex: Int,
    ): Int {
        val byId = prefs.selectedLayerId?.let { id -> layers.indexOfFirst { it.id.value == id } } ?: -1
        if (byId >= 0) {
            return byId
        }
        if (prefs.selectedIndex in layers.indices) {
            return prefs.selectedIndex
        }
        return if (jsonSelectedIndex in layers.indices) jsonSelectedIndex else -1
    }

    /** 视点：本地存过就用本地的，否则用新包里的。 */
    fun resolveViewpoint(prefs: LayerPrefs, jsonViewpoint: MapViewExtent?): MapViewExtent? =
        prefs.viewpoint ?: jsonViewpoint

    /**
     * 把当前界面状态收成偏好。以 [base] 为底，保证工程里已消失的键不丢。
     */
    fun capture(
        entries: List<LayerEntry>,
        base: LayerPrefs,
        expandedGroups: Set<String>,
        viewpoint: MapViewExtent?,
        selectedIndex: Int,
    ): LayerPrefs {
        val merged = HashMap(base.layers)
        entries.forEach { merged[it.id.value] = it.visible }
        return base.copy(
            layers = merged,
            expandedGroups = expandedGroups,
            viewpoint = viewpoint ?: base.viewpoint,
            selectedIndex = selectedIndex,
            selectedLayerId = entries.getOrNull(selectedIndex)?.id?.value ?: base.selectedLayerId,
        )
    }
}
