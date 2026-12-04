package com.fshake.mapboard.contract.layers

/**
 * 字段类型（layers.json 的 `Fields[].Type`）。
 *
 * 这是历史快照：加载图层后会被 layers.geodatabase 里的真实类型覆盖。
 */
enum class FieldInfoType(val value: Int, val displayName: String) {
    INTEGER(0, "Integer"),
    FLOAT(1, "Float"),
    DATE(2, "Date"),
    TEXT(3, "Text"),
    DATE_TIME(4, "DateTime"),
    ;

    companion object {
        fun fromValue(value: Int): FieldInfoType? = entries.firstOrNull { it.value == value }
    }
}

/** 便捷函数：非 0..4 返回 null（原值仍保留在 DTO 里）。 */
fun fieldInfoTypeOrNull(value: Int): FieldInfoType? = FieldInfoType.fromValue(value)

/** 底图类型（本环节只放表，不读 config.json）。 */
enum class BaseLayerType(val value: Int, val displayName: String) {
    WEB_TILED_LAYER(0, "WebTiledLayer"),
    RASTER_LAYER(1, "RasterLayer"),
    SHAPEFILE_LAYER(2, "ShapefileLayer"),
    TPK_LAYER(3, "TpkLayer"),
    WMS_LAYER(4, "WmsLayer"),

    /** 已标记 Obsolete，但仍占位。 */
    ESRI_OBSOLETE(5, "Esri"),
    WMTS_LAYER(6, "WmtsLayer"),
    ;

    companion object {
        fun fromValue(value: Int): BaseLayerType? = entries.firstOrNull { it.value == value }
    }
}

/** 标注冲突策略；JSON 缺键时的默认值是 1（Dynamic）。 */
enum class LabelDeconflictionStrategy(val value: Int, val displayName: String) {
    AUTOMATIC(0, "Automatic"),
    DYNAMIC(1, "Dynamic"),
    NONE(2, "None"),
    STATIC(3, "Static"),
    DYNAMIC_NEVER_REMOVE(4, "DynamicNeverRemove"),
    ;

    companion object {
        const val DEFAULT_VALUE: Int = 1

        fun fromValue(value: Int): LabelDeconflictionStrategy? = entries.firstOrNull { it.value == value }
    }
}

/** 标注文字布局；JSON 缺键时的默认值是 0（Automatic）。 */
enum class LabelTextLayout(val value: Int, val displayName: String) {
    AUTOMATIC(0, "Automatic"),
    HORIZONTAL(1, "Horizontal"),
    PERPENDICULAR(2, "Perpendicular"),
    STRAIGHT(3, "Straight"),
    FOLLOW_FEATURE(4, "FollowFeature"),
    ;

    companion object {
        fun fromValue(value: Int): LabelTextLayout? = entries.firstOrNull { it.value == value }
    }
}

/** 要素渲染模式；非 0..2 一律钳成 0（与 .NET LayerDisplay setter 一致）。 */
enum class FeatureRenderingMode(val value: Int, val displayName: String) {
    AUTOMATIC(0, "Automatic"),
    STATIC(1, "Static"),
    DYNAMIC(2, "Dynamic"),
    ;

    companion object {
        fun fromValue(value: Int): FeatureRenderingMode? = entries.firstOrNull { it.value == value }

        fun clamp(value: Int): Int = fromValue(value)?.value ?: AUTOMATIC.value
    }
}

/**
 * 线符号箭头位置。
 *
 * layers.json 的 `Arrow` 不是枚举原值：0 = 无箭头，n>0 表示 `SimpleLineSymbolMarkerPlacement(n-1)`。
 */
enum class LineMarkerPlacement(val value: Int, val displayName: String) {
    BEGIN(0, "Begin"),
    END(1, "End"),
    BEGIN_AND_END(2, "BeginAndEnd"),
    ;

    companion object {
        /** 0 或负数 → null（无箭头）；4 及以上一律 BeginAndEnd。 */
        fun fromArrowValue(arrow: Int): LineMarkerPlacement? = when {
            arrow <= 0 -> null
            arrow == 1 -> BEGIN
            arrow == 2 -> END
            else -> BEGIN_AND_END
        }
    }
}

/**
 * Esri 样式枚举的整数表与钳制函数。
 *
 * `:contract` 不引 Esri，只提供“整数 → 名字/语义”的纯数据，A2 再映射到 Esri 枚举。
 * 表项顺序即枚举值，越界值原样保留在 DTO 里，这里按索引查名返回 null。
 */
object StyleEnums {

    /** SimpleFillSymbolStyle（8 项）。 */
    val simpleFillSymbolStyles: List<String> = listOf(
        "BackwardDiagonal",
        "Cross",
        "DiagonalCross",
        "ForwardDiagonal",
        "Horizontal",
        "Null",
        "Solid",
        "Vertical",
    )

    /** SimpleLineSymbolStyle（12 项）。 */
    val simpleLineSymbolStyles: List<String> = listOf(
        "Dash",
        "DashDot",
        "DashDotDot",
        "Dot",
        "Null",
        "Solid",
        "LongDash",
        "LongDashDot",
        "ShortDash",
        "ShortDashDot",
        "ShortDashDotDot",
        "ShortDot",
    )

    /** SimpleMarkerSymbolStyle（6 项，200.8 只到 5）。 */
    val simpleMarkerSymbolStyles: List<String> = listOf(
        "Circle",
        "Cross",
        "Diamond",
        "Square",
        "Triangle",
        "X",
    )

    fun fillStyleName(value: Int): String? = simpleFillSymbolStyles.getOrNull(value)

    fun lineStyleName(value: Int): String? = simpleLineSymbolStyles.getOrNull(value)

    fun markerStyleName(value: Int): String? = simpleMarkerSymbolStyles.getOrNull(value)

    fun clampRenderingMode(value: Int): Int = FeatureRenderingMode.clamp(value)

    fun arrowPlacement(arrow: Int): LineMarkerPlacement? = LineMarkerPlacement.fromArrowValue(arrow)
}
