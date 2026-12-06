package com.fshake.mapboard.domain.model

/**
 * 编辑会话处在哪一步。
 *
 * [CREATING] 与 [EDITING] 在 SDK 侧是同一个“编辑器已启动”，分开只是为了区分保存时要
 * `addFeature` 还是 `updateFeature`，以及界面文案（“正在绘制” / “正在编辑”）。
 */
enum class EditMode {
    NONE,
    CREATING,
    EDITING,
}

/**
 * 编辑器里当前选中的是什么。
 *
 * 只保留界面需要的粒度：要不要点亮“删除选中”，以及“删除部分”是否可用。
 * 节点与中点分开，是因为只有真顶点能删——中点删掉会把相邻两段并成一段，语义不同。
 */
enum class EditElement {
    NONE,
    VERTEX,
    MID_VERTEX,
    PART,
    GEOMETRY,
}

/**
 * 编辑会话的完整界面状态。
 *
 * 这个类型刻意不出现任何 Esri 类型：`:data` 把 `GeometryEditor` 的几个 StateFlow 合成成
 * 它，`:app` 只读它。这样“按钮该不该亮”这类判断可以脱离设备单测。
 */
data class EditingState(
    val mode: EditMode = EditMode.NONE,
    val layerId: LayerId? = null,
    val layerName: String? = null,
    val geometryKind: GeometryKind = GeometryKind.UNKNOWN,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val selectedElement: EditElement = EditElement.NONE,
    val partCount: Int = 0,
    val vertexCount: Int = 0,
    val dirty: Boolean = false,
) {
    /** 会话是否在进行（绘制或编辑）。 */
    val active: Boolean get() = mode != EditMode.NONE

    /**
     * “删除选中”只对节点、中点、部分有意义；整条几何不在这里删（那是删除要素）。
     *
     * 部件还要看数量：只剩一个部件时删掉它等于把几何删空，保存只会得到“图形不完整”。
     */
    val canDeleteSelection: Boolean
        get() = when (selectedElement) {
            EditElement.VERTEX, EditElement.MID_VERTEX -> true
            EditElement.PART -> partCount > 1
            else -> false
        }

    /**
     * “新增部分”只在线/面、且编辑器已启动时可用。
     *
     * 点没有部件概念；新建与编辑都允许（2026-12-06 裁决 Q7=B）。
     */
    val canAddPart: Boolean
        get() = active && geometryKind != GeometryKind.POINT && geometryKind != GeometryKind.UNKNOWN

    /** 只有一个部件时不能删——删光就没有几何了。 */
    val canDeletePart: Boolean
        get() = selectedElement == EditElement.PART && partCount > 1
}

/**
 * 属性编辑要写到哪去。
 *
 * 会话内（新建或编辑中的要素还没落库）与表内已有要素是两条路径：前者只改内存里的
 * `Feature`，随“保存”一起提交；后者当场 `updateFeature`。界面只需要表达“当前是哪一个”。
 */
sealed interface AttributeTarget {
    /** 当前编辑会话里的要素（新建的草稿要素，或正在改几何的那一条）。 */
    data object CurrentSession : AttributeTarget

    /** 表里已经存在的要素，按图层与 OID 定位。 */
    data class Feature(val layerId: LayerId, val objectId: Long) : AttributeTarget
}
