package com.fshake.mapboard.data.map

import com.arcgismaps.Color
import com.arcgismaps.mapping.labeling.ArcadeLabelExpression
import com.arcgismaps.mapping.labeling.LabelDeconflictionStrategy
import com.arcgismaps.mapping.labeling.LabelDefinition
import com.arcgismaps.mapping.labeling.LabelOverlapStrategy
import com.arcgismaps.mapping.labeling.LabelRepeatStrategy
import com.arcgismaps.mapping.labeling.LabelTextLayout
import com.arcgismaps.mapping.symbology.FontStyle
import com.arcgismaps.mapping.symbology.FontWeight
import com.arcgismaps.mapping.symbology.Renderer
import com.arcgismaps.mapping.symbology.SimpleFillSymbol
import com.arcgismaps.mapping.symbology.SimpleFillSymbolStyle
import com.arcgismaps.mapping.symbology.SimpleLineSymbol
import com.arcgismaps.mapping.symbology.SimpleLineSymbolMarkerPlacement
import com.arcgismaps.mapping.symbology.SimpleLineSymbolMarkerStyle
import com.arcgismaps.mapping.symbology.SimpleLineSymbolStyle
import com.arcgismaps.mapping.symbology.SimpleMarkerSymbol
import com.arcgismaps.mapping.symbology.SimpleMarkerSymbolStyle
import com.arcgismaps.mapping.symbology.SimpleRenderer
import com.arcgismaps.mapping.symbology.Symbol
import com.arcgismaps.mapping.symbology.TextSymbol
import com.fshake.mapboard.contract.color.MbColor
import com.fshake.mapboard.domain.style.LabelSpec
import com.fshake.mapboard.domain.style.RendererPlan
import com.fshake.mapboard.domain.style.SymbolSpec
import javax.inject.Inject
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import timber.log.Timber

/**
 * 把纯规格翻译成 Esri 对象——全项目唯一造符号/渲染器/标注的地方。
 *
 * 这里刻意不做任何判断（钳制、回落、拆分都在领域层做完），只负责“说 Esri 的话”：
 * 一旦出错就是映射表写错了，不是数据的问题。
 */
class EsriStyleFactory @Inject constructor() {

    fun symbol(spec: SymbolSpec): Symbol = when (spec) {
        is SymbolSpec.Marker -> SimpleMarkerSymbol(
            markerStyle(spec.style),
            color(spec.color),
            spec.size.toFloat(),
        ).apply {
            outline = SimpleLineSymbol(
                lineStyle(spec.outlineStyle),
                color(spec.outlineColor),
                spec.outlineWidth.toFloat(),
            )
        }

        is SymbolSpec.Line -> SimpleLineSymbol(
            lineStyle(spec.style),
            color(spec.color),
            spec.width.toFloat(),
        ).apply {
            spec.arrow?.let {
                markerStyle = SimpleLineSymbolMarkerStyle.Arrow
                markerPlacement = markerPlacement(it)
            }
        }

        is SymbolSpec.Fill -> SimpleFillSymbol(
            fillStyle(spec.style),
            color(spec.color),
            SimpleLineSymbol(
                lineStyle(spec.outlineStyle),
                color(spec.outlineColor),
                spec.outlineWidth.toFloat(),
            ),
        )
    }

    fun renderer(plan: RendererPlan, fallback: SymbolSpec): Renderer = when (plan) {
        is RendererPlan.RawJson -> Renderer.fromJsonOrNull(plan.json) ?: run {
            Timber.w("渲染器 JSON 无法解析，退回默认符号")
            SimpleRenderer(symbol(fallback))
        }

        is RendererPlan.UniqueValues -> {
            // SDK 没有可用的 UniqueValueRenderer 公开构造（四参构造是 internal），
            // 只能拼成标准的 uniqueValue 渲染器 JSON 再解析——这也是 webmap 的通用格式
            Renderer.fromJsonOrNull(uniqueValueJson(plan)) ?: run {
                Timber.w("唯一值渲染器构造失败，退回默认符号")
                SimpleRenderer(symbol(plan.defaultSymbol))
            }
        }

        is RendererPlan.DefaultOnly -> SimpleRenderer(symbol(plan.symbol))
    }

    private fun uniqueValueJson(plan: RendererPlan.UniqueValues): String = buildJsonObject {
        put("type", "uniqueValue")
        plan.fieldNames.forEachIndexed { index, name ->
            if (index < MAX_UNIQUE_VALUE_FIELDS) {
                put("field${index + 1}", name)
            }
        }
        put("fieldDelimiter", ",")
        put("defaultSymbol", Json.parseToJsonElement(symbol(plan.defaultSymbol).toJson()))
        putJsonArray("uniqueValueInfos") {
            plan.entries.forEach { entry ->
                addJsonObject {
                    put("value", uniqueValueOf(entry.values))
                    put("label", entry.label)
                    put("symbol", Json.parseToJsonElement(symbol(entry.symbol).toJson()))
                }
            }
        }
    }.toString()

    /**
     * 一条唯一值的 `value`。
     *
     * 单字段且值是真数字时写成 JSON 数字：Esri 的唯一值匹配按值相等比较，
     * 整数列压成字符串 `"120201"` 会匹配不上 120201（桌面端也是把强类型值交给
     * `new UniqueValue(...)` 的第三个实参，见 `MapBoard.Core/Util/StyleUtility.cs:194-207`）。
     *
     * 多字段的情况 Esri 的可序列化形式就是分隔符连接后的字符串，这里保持字符串——
     * 类型化在这条路径上无法表达，压成字符串是唯一选择。
     */
    private fun uniqueValueOf(values: List<Any>): JsonElement {
        val single = values.singleOrNull()
        return if (single is Number) {
            JsonPrimitive(single)
        } else {
            JsonPrimitive(values.joinToString(","))
        }
    }

    /**
     * 逐条建标注定义；调用方负责先清空图层的活列表再全部加进来。
     *
     * 返回条数可能少于 [specs]：`UseRawJson` 的标注 JSON 解析不了时跳过该条并记警告
     * （这是 `labelsEnabled` 必须以返回值为准的原因）。
     */
    fun labelDefinitions(specs: List<LabelSpec>): List<LabelDefinition> = specs.mapNotNull { spec ->
        when (spec) {
            is LabelSpec.RawJson -> LabelDefinition.fromJsonOrNull(spec.json) ?: run {
                Timber.w("标注 JSON 无法解析，已跳过该条")
                null
            }

            is LabelSpec.Fields -> {
                if (spec.degradedFromRawJson) {
                    Timber.w("标注声明了 UseRawJson 但没有可用的 JSON，已退化为按键构造")
                }
                fieldsDefinition(spec)
            }
        }
    }

    private fun fieldsDefinition(spec: LabelSpec.Fields): LabelDefinition {
        val textSymbol = TextSymbol().apply {
            text = ""
            color = color(spec.fontColor)
            size = spec.fontSize.toFloat()
            spec.fontFamily?.let { fontFamily = it }
            fontWeight = if (spec.bold) FontWeight.Bold else FontWeight.Normal
            fontStyle = if (spec.italic) FontStyle.Italic else FontStyle.Normal
            haloColor = color(spec.haloColor)
            haloWidth = spec.haloWidth.toFloat()
            backgroundColor = color(spec.backgroundColor)
            outlineColor = color(spec.outlineColor)
            outlineWidth = spec.outlineWidth.toFloat()
        }
        return LabelDefinition(ArcadeLabelExpression(spec.expression), textSymbol).apply {
            whereClause = spec.whereClause
            spec.minScale?.let { minScale = it }
            textLayout = textLayout(spec.layout)
            deconflictionStrategy = deconfliction(spec.deconfliction)
            repeatDistance = spec.repeatDistance
            repeatStrategy = if (spec.allowRepeat) LabelRepeatStrategy.Repeat else LabelRepeatStrategy.None
            val overlap = if (spec.allowOverlap) LabelOverlapStrategy.Allow else LabelOverlapStrategy.Exclude
            labelOverlapStrategy = overlap
            featureInteriorOverlapStrategy = overlap
            featureBoundaryOverlapStrategy = overlap
        }
    }

    fun color(value: MbColor): Color = Color(value.argb)

    // ---- 整数 → Esri 枚举（数值顺序来自 C# 枚举，见 contract 的 StyleEnums） ----

    fun fillStyle(value: Int): SimpleFillSymbolStyle = when (value) {
        0 -> SimpleFillSymbolStyle.BackwardDiagonal
        1 -> SimpleFillSymbolStyle.Cross
        2 -> SimpleFillSymbolStyle.DiagonalCross
        3 -> SimpleFillSymbolStyle.ForwardDiagonal
        4 -> SimpleFillSymbolStyle.Horizontal
        5 -> SimpleFillSymbolStyle.Null
        7 -> SimpleFillSymbolStyle.Vertical
        else -> SimpleFillSymbolStyle.Solid
    }

    fun lineStyle(value: Int): SimpleLineSymbolStyle = when (value) {
        0 -> SimpleLineSymbolStyle.Dash
        1 -> SimpleLineSymbolStyle.DashDot
        2 -> SimpleLineSymbolStyle.DashDotDot
        3 -> SimpleLineSymbolStyle.Dot
        4 -> SimpleLineSymbolStyle.Null
        6 -> SimpleLineSymbolStyle.LongDash
        7 -> SimpleLineSymbolStyle.LongDashDot
        8 -> SimpleLineSymbolStyle.ShortDash
        9 -> SimpleLineSymbolStyle.ShortDashDot
        10 -> SimpleLineSymbolStyle.ShortDashDotDot
        11 -> SimpleLineSymbolStyle.ShortDot
        else -> SimpleLineSymbolStyle.Solid
    }

    fun markerStyle(value: Int): SimpleMarkerSymbolStyle = when (value) {
        1 -> SimpleMarkerSymbolStyle.Cross
        2 -> SimpleMarkerSymbolStyle.Diamond
        3 -> SimpleMarkerSymbolStyle.Square
        4 -> SimpleMarkerSymbolStyle.Triangle
        5 -> SimpleMarkerSymbolStyle.X
        else -> SimpleMarkerSymbolStyle.Circle
    }

    fun markerPlacement(value: com.fshake.mapboard.contract.layers.LineMarkerPlacement): SimpleLineSymbolMarkerPlacement =
        when (value) {
            com.fshake.mapboard.contract.layers.LineMarkerPlacement.BEGIN -> SimpleLineSymbolMarkerPlacement.Begin
            com.fshake.mapboard.contract.layers.LineMarkerPlacement.END -> SimpleLineSymbolMarkerPlacement.End
            com.fshake.mapboard.contract.layers.LineMarkerPlacement.BEGIN_AND_END ->
                SimpleLineSymbolMarkerPlacement.BeginAndEnd
        }

    fun textLayout(value: Int): LabelTextLayout = when (value) {
        1 -> LabelTextLayout.Horizontal
        2 -> LabelTextLayout.Perpendicular
        3 -> LabelTextLayout.Straight
        4 -> LabelTextLayout.FollowFeature
        else -> LabelTextLayout.Automatic
    }

    fun deconfliction(value: Int): LabelDeconflictionStrategy = when (value) {
        0 -> LabelDeconflictionStrategy.Automatic
        2 -> LabelDeconflictionStrategy.None
        3 -> LabelDeconflictionStrategy.Static
        4 -> LabelDeconflictionStrategy.DynamicNeverRemove
        else -> LabelDeconflictionStrategy.Dynamic
    }

    private companion object {
        /** 唯一值渲染器最多支持三个字段，与 Esri 的 field1/field2/field3 一致。 */
        const val MAX_UNIQUE_VALUE_FIELDS = 3
    }
}
