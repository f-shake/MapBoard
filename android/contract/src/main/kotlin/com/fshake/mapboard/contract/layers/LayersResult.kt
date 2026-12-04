package com.fshake.mapboard.contract.layers

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull

/** layers.json 解码过程中的致命错误码。 */
enum class LayersErrorCode {
    /** 文件读不出来。 */
    UNREADABLE,

    /** 整份不是合法 JSON（或根节点不是对象）。 */
    NOT_JSON,

    /** `"Layers": null`。 */
    LAYERS_IS_NULL,

    /** `Layers` 不是数组。 */
    LAYERS_NOT_ARRAY,

    /** `SelectedIndex` 不是整数 token（`1.0`、`"1"`、`[1]`、对象都算）。 */
    SELECTED_INDEX_NOT_INTEGER,

    /** `SelectedIndex` 是整数但超出 Int 范围。 */
    SELECTED_INDEX_OUT_OF_RANGE,

    /** 图层内某个字段类型不对。 */
    LAYER_FIELD_TYPE,

    /** 颜色字段显式为 null（.NET 同样会抛异常）。 */
    COLOR_IS_NULL,
}

/**
 * layers.json 的解码失败。
 *
 * [index] 是 Layers 数组下标（0 起）；[field] 是出错字段的路径（如 `Renderer.DefaultSymbol.FillColor`）。
 * [message] 供日志与测试使用，面向用户的文案用 [userMessage]（模板见计划 §7.2）。
 */
class LayersDecodeException(
    val code: LayersErrorCode,
    message: String,
    cause: Throwable? = null,
    val path: String = "",
    val index: Int = -1,
    val field: String = "",
    val actualType: String = "",
    val detail: String = "",
) : Exception(message, cause) {

    /** 计划 §7.2 的文案模板，A2 的导入失败提示直接复用。 */
    fun userMessage(): String = when (code) {
        LayersErrorCode.UNREADABLE -> "无法读取图层配置文件“$path”：$detail"
        LayersErrorCode.NOT_JSON -> "图层配置文件“$path”不是合法的 JSON：$detail"
        LayersErrorCode.LAYERS_IS_NULL -> "图层配置文件“$path”的 Layers 字段为 null，配置已损坏"
        LayersErrorCode.LAYERS_NOT_ARRAY -> "图层配置文件“$path”的 Layers 字段不是数组（实际为 $actualType）"
        LayersErrorCode.SELECTED_INDEX_NOT_INTEGER ->
            "图层配置文件“$path”的 SelectedIndex 字段类型不正确（实际为 $actualType，应为整数）"
        LayersErrorCode.SELECTED_INDEX_OUT_OF_RANGE -> "图层配置文件“$path”的 SelectedIndex 字段数值超出范围"
        LayersErrorCode.LAYER_FIELD_TYPE -> "图层配置文件“$path”中存在无法解析的图层（第 $index 个）：$detail"
        LayersErrorCode.COLOR_IS_NULL -> "图层配置文件“$path”第 $index 个图层的 $field 为 null（.NET 端同样会失败）"
    }
}

/** 解码过程中的非致命问题。 */
sealed interface LayersWarning {
    /** Layers 数组里出现 null/数字/字符串/数组，该元素被跳过。 */
    data class NonObjectLayerSkipped(val elementIndex: Int) : LayersWarning

    /** SourceName 缺键或为 null（.NET 会生成随机名，Kotlin 不生成）。 */
    data class MissingSourceName(val layerIndex: Int, val layerName: String?) : LayersWarning

    /** Display/Interaction/Renderer 显式为 null，已回落到默认值（.NET 是延迟 NRE）。 */
    data class DefaultedObject(val layerIndex: Int, val field: String) : LayersWarning

    /** 颜色字符串不是可识别颜色，已按透明黑处理。 */
    data class UnknownColorName(val layerIndex: Int, val field: String, val raw: String) : LayersWarning

    /** MapViewExtentJson 类型不对或内层 JSON 解析失败。 */
    data class InvalidMapViewExtent(val detail: String) : LayersWarning
}

/** LayersCodec 的结果：成功带项目，失败带异常。 */
sealed interface LayersDecodeResult {
    data class Success(val project: LayersProject) : LayersDecodeResult
    data class Failure(val error: LayersDecodeException) : LayersDecodeResult
}

/** JSON 元素的中文类型名，用于错误与警告文案。 */
internal fun jsonTypeName(element: JsonElement?): String = when (element) {
    null, is JsonNull -> "null"
    is JsonObject -> "对象"
    is JsonArray -> "数组"
    is JsonPrimitive -> when {
        element.isString -> "字符串"
        element.booleanOrNull != null -> "布尔"
        element.doubleOrNull != null ->
            if (element.content.contains('.') || element.content.contains('e', ignoreCase = true)) "小数" else "整数"
        else -> "未知"
    }
}
