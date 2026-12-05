package com.fshake.mapboard.domain.model

/**
 * 图层的几何类型（与 Esri 解耦的领域概念）。
 *
 * `:data` 用 [com.arcgismaps.geometry.GeometryType] 映射到它，规划器只认它，
 * 这样符号/标注的决策逻辑可以脱离设备单测。
 */
enum class GeometryKind {
    POINT,
    LINE,
    POLYGON,

    /** 无几何或无法识别；不参与渲染，只用于让规划函数保持全函数。 */
    UNKNOWN,
}
