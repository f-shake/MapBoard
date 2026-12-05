package com.fshake.mapboard.domain.model

/** 分组可见性的三态：全可见、全隐藏、部分可见。 */
enum class GroupVisibility {
    AllVisible,
    AllHidden,
    Mixed,
}

/**
 * 图层面板里的一个分组。
 *
 * 分组名来自 `layers.json` 的 `Group`；没有分组的图层统一归到 [UNGROUPED]，
 * 且这一组永远排在最前（与现版一致）。展开状态由偏好决定：
 * **默认全部展开**（偏好里从没存过展开集合时用 [allExpanded] 兜底），收起同样生效。
 */
data class LayerGroup(
    val name: String,
    val layers: List<LayerEntry>,
    val visibility: GroupVisibility,
    val expanded: Boolean,
)

/** 分组计算（纯函数，方便单测覆盖三态与排序）。 */
object LayerGroups {

    const val UNGROUPED: String = "（无）"

    /**
     * “全部展开”对应的展开集合：偏好里 `expandedGroups` 为空时用它当默认值
     * （用户 2026-12-05 要求图层分组默认全部展开）。
     */
    fun allExpanded(entries: List<LayerEntry>): Set<String> =
        entries.mapNotNullTo(LinkedHashSet()) { it.info.group?.takeIf(String::isNotBlank) } + UNGROUPED

    fun build(entries: List<LayerEntry>, expandedGroups: Set<String>): List<LayerGroup> {
        val grouped = LinkedHashMap<String, MutableList<LayerEntry>>()
        entries.forEach { entry ->
            val name = entry.info.group?.takeIf { it.isNotBlank() } ?: UNGROUPED
            grouped.getOrPut(name) { mutableListOf() } += entry
        }
        val ungrouped = grouped.remove(UNGROUPED)
        val result = ArrayList<LayerGroup>(grouped.size + 1)
        ungrouped?.let { result += toGroup(UNGROUPED, it, expandedGroups) }
        grouped.forEach { (name, layers) -> result += toGroup(name, layers, expandedGroups) }
        return result
    }

    /** 点组头要切到的目标状态：全可见 → 全隐藏；其余 → 全可见。 */
    fun targetVisibility(visibility: GroupVisibility): Boolean = visibility != GroupVisibility.AllVisible

    fun of(entries: List<LayerEntry>, name: String): GroupVisibility {
        val count = entries.count { it.visible }
        return when {
            count == 0 -> GroupVisibility.AllHidden
            count == entries.size -> GroupVisibility.AllVisible
            else -> GroupVisibility.Mixed
        }
    }

    private fun toGroup(name: String, layers: List<LayerEntry>, expanded: Set<String>): LayerGroup =
        LayerGroup(
            name = name,
            layers = layers,
            visibility = of(layers, name),
            expanded = name in expanded,
        )
}
