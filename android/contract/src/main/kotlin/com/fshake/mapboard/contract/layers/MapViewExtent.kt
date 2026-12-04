package com.fshake.mapboard.contract.layers

import com.fshake.mapboard.contract.ContractJson
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 地图视点包络（Web Mercator）。
 *
 * 来自 layers.json 的 `MapViewExtentJson`：一个内嵌 JSON 的字符串（双重编码），
 * 对应 Esri `Envelope.ToJson()` 的 `xmin/ymin/xmax/ymax/spatialReference`。
 * 它不是图层范围。
 */
data class MapViewExtent(
    val xmin: Double,
    val ymin: Double,
    val xmax: Double,
    val ymax: Double,
    val wkid: Int,
    val latestWkid: Int?,
) {

    companion object {

        /**
         * 解析双重编码的内层 JSON。
         *
         * 任何结构问题都返回 [MapViewExtentParseResult.Invalid]，由调用方转成
         * `InvalidMapViewExtent` 警告；解析失败不影响 layers.json 整体加载。
         */
        fun parseExtentJson(json: String): MapViewExtentParseResult {
            val root: JsonElement = try {
                ContractJson.parseToJsonElement(json.trim())
            } catch (e: Exception) {
                return MapViewExtentParseResult.Invalid("内层 JSON 无法解析：${e.message}")
            }
            if (root !is JsonObject) {
                return MapViewExtentParseResult.Invalid("内层 JSON 根节点不是对象（实际为 ${jsonTypeName(root)}）")
            }
            val xmin = root.doubleValue("xmin") ?: return invalidBound("xmin")
            val ymin = root.doubleValue("ymin") ?: return invalidBound("ymin")
            val xmax = root.doubleValue("xmax") ?: return invalidBound("xmax")
            val ymax = root.doubleValue("ymax") ?: return invalidBound("ymax")

            val spatialReference = root["spatialReference"]
            if (spatialReference == null || spatialReference is JsonNull) {
                return MapViewExtentParseResult.Invalid("缺少 spatialReference")
            }
            if (spatialReference !is JsonObject) {
                return MapViewExtentParseResult.Invalid("spatialReference 不是对象（实际为 ${jsonTypeName(spatialReference)}）")
            }
            val wkid = spatialReference.intValue("wkid")
                ?: return MapViewExtentParseResult.Invalid("spatialReference.wkid 缺失或不是整数")
            val latestWkid = when (val element = spatialReference["latestWkid"]) {
                null, is JsonNull -> null
                else -> spatialReference.intValue("latestWkid")
                    ?: return MapViewExtentParseResult.Invalid("spatialReference.latestWkid 不是整数")
            }
            return MapViewExtentParseResult.Valid(MapViewExtent(xmin, ymin, xmax, ymax, wkid, latestWkid))
        }

        private fun invalidBound(name: String): MapViewExtentParseResult =
            MapViewExtentParseResult.Invalid("$name 缺失或不是数值")

        private fun JsonObject.doubleValue(key: String): Double? {
            val element = this[key] ?: return null
            if (element !is JsonPrimitive || element.isString) {
                return null
            }
            return element.content.toDoubleOrNull()
        }

        private fun JsonObject.intValue(key: String): Int? {
            val element = this[key] ?: return null
            if (element !is JsonPrimitive || element.isString) {
                return null
            }
            val content = element.content
            content.toIntOrNull()?.let { return it }
            val asDouble = content.toDoubleOrNull() ?: return null
            if (asDouble % 1.0 != 0.0 || asDouble < Int.MIN_VALUE || asDouble > Int.MAX_VALUE) {
                return null
            }
            return asDouble.toInt()
        }
    }
}

/** MapViewExtentJson 的解析结果。 */
sealed interface MapViewExtentParseResult {
    data class Valid(val extent: MapViewExtent) : MapViewExtentParseResult
    data class Invalid(val detail: String) : MapViewExtentParseResult
}
