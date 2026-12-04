package com.fshake.mapboard.contract.layers

import com.fshake.mapboard.contract.color.MbColor

/**
 * layers.json 的顶层模型。
 *
 * [mapViewExtentJson] 是原始的双重编码字符串：即使内层 JSON 解析失败也原样保留，
 * 供调用方（A2）在需要时重试或写回，避免只读端丢数据。
 * [warnings] 是解码过程中积累的非致命问题，顺序与出现顺序一致。
 */
data class LayersProject(
    val mapViewExtent: MapViewExtent?,
    val selectedIndex: Int,
    val layers: List<LayerInfo>,
    val warnings: List<LayersWarning>,
    val mapViewExtentJson: String? = null,
)

/** 图层（Layers[] 的元素），10 个键，顺序即 .NET 写盘顺序。 */
data class LayerInfo(
    val definitionExpression: String = "",
    val display: LayerDisplay = LayerDisplay(),
    val fields: List<FieldInfo> = emptyList(),
    val group: String? = null,
    val interaction: LayerInteraction = LayerInteraction(),
    val labels: List<LabelInfo> = emptyList(),
    val layerVisible: Boolean = true,
    val name: String? = null,
    val renderer: UniqueValueRendererInfo = UniqueValueRendererInfo(),
    val sourceName: String? = null,
)

/**
 * 显示参数。
 *
 * 注意：.NET 的同名属性 setter 会把 MaxScale/MinScale 的负数钳到 0、把 Opacity 钳到 [0,1]；
 * 解码器保留 JSON 原值，钳制交给使用方（与 StyleEnums 的 renderingMode 钳制口径一致）。
 */
data class LayerDisplay(
    val maxScale: Double = 0.0,
    val minScale: Double = 0.0,
    val opacity: Double = 1.0,
    val renderingMode: Int = 0,
)

/** 字段定义；[type] 是 FieldInfoType 的整数值，保留原值不校验。 */
data class FieldInfo(
    val displayName: String = "",
    val name: String? = null,
    val type: Int = 0,
)

/** 图层交互开关。 */
data class LayerInteraction(
    val canSelect: Boolean = true,
    val canCatch: Boolean = true,
    val canEdit: Boolean = true,
)

/** 唯一值渲染器配置；[symbols] 的 key 是唯一值文本（多字段用 | 连接）。 */
data class UniqueValueRendererInfo(
    val defaultSymbol: SymbolInfo? = null,
    val keyFieldName: String? = null,
    val symbols: Map<String, SymbolInfo> = emptyMap(),
    val useRawJson: Boolean = false,
    val rawJson: String? = null,
)

/** 符号定义；同一实例在不同几何类型下只有部分字段生效。 */
data class SymbolInfo(
    val arrow: Int = 0,
    val fillColor: MbColor = MbColor.GREEN,
    val fillStyle: Int = 6,
    val lineColor: MbColor = MbColor.RED,
    val lineStyle: Int = 5,
    val outlineWidth: Double = 2.0,
    val pointStyle: Int = 0,
    val size: Double = 6.0,
)

/** 标注定义，20 个键。 */
data class LabelInfo(
    val allowOverlap: Boolean = false,
    val allowRepeat: Boolean = false,
    val backgroundColor: MbColor = MbColor.TRANSPARENT,
    val bold: Boolean = false,
    val deconflictionStrategy: Int = 1,
    val expression: String? = null,
    val fontColor: MbColor = MbColor.BLACK,
    val fontFamily: String? = null,
    val fontSize: Double = 10.0,
    val haloColor: MbColor = MbColor.CORNSILK,
    val haloWidth: Double = 1.5,
    val italic: Boolean = false,
    val layout: Int = 0,
    val minScale: Double = 0.0,
    val outlineColor: MbColor = MbColor.TRANSPARENT,
    val outlineWidth: Double = 0.0,
    val repeatDistance: Int = 100,
    val whereClause: String = "",
    val useRawJson: Boolean = false,
    val rawJson: String? = null,
)
