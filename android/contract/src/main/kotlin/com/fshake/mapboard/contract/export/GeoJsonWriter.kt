package com.fshake.mapboard.contract.export

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** 一个几何形状；坐标一律 WGS84 经纬度，顺序与 GeoJSON 一致（经度在前）。 */
sealed interface GeoJsonGeometry {

    data class Point(val longitude: Double, val latitude: Double) : GeoJsonGeometry

    data class LineString(val coordinates: List<Pair<Double, Double>>) : GeoJsonGeometry

    /** 多段折线：段与段之间没有连线，不能拼成一条 LineString（会凭空多出直线）。 */
    data class MultiLineString(val lines: List<List<Pair<Double, Double>>>) : GeoJsonGeometry

    data class Polygon(val rings: List<List<Pair<Double, Double>>>) : GeoJsonGeometry
}

/** 一个要素：属性 + 几何。属性值统一用字符串，由调用方决定格式化口径。 */
data class GeoJsonFeature(
    val properties: Map<String, String>,
    val geometry: GeoJsonGeometry,
)

/**
 * 图层导出为 GeoJSON（RFC 7946）。
 *
 * 三条约定：
 * - 外层固定是 `FeatureCollection`，桌面端的 GeoJSON 导入吃的就是这个形态；
 * - 坐标保留 7 位小数：约 1 厘米，够用且文件不会因为浮点尾巴膨胀；
 * - 不写 `crs` 字段：RFC 7946 规定就是 WGS84，写了反而有工具当成旧格式拒绝。
 *
 * 属性全是字符串：GeoJSON 允许数字/布尔，但图层字段类型来自 geodatabase，把“看起来是数字”
 * 的字符串推断成数字会在导出再导入时改变字段类型；宁可原样带成字符串。
 */
object GeoJsonWriter {

    private val OutputJson = Json {
        prettyPrint = true
        prettyPrintIndent = "  "
    }

    fun featureCollection(features: List<GeoJsonFeature>): String {
        val root: JsonElement = buildJsonObject {
            put("type", "FeatureCollection")
            put("features", buildJsonArray { features.forEach { add(feature(it)) } })
        }
        return OutputJson.encodeToString(JsonElement.serializer(), root)
    }

    /** 单个要素的 JSON（分块导出用：调用方自己拼 FeatureCollection 的外壳与逗号）。 */
    fun featureJson(feature: GeoJsonFeature): String =
        OutputJson.encodeToString(JsonObject.serializer(), feature(feature))

    private fun feature(feature: GeoJsonFeature): JsonObject = buildJsonObject {
        put("type", "Feature")
        put("properties", buildJsonObject {
            feature.properties.forEach { (key, value) -> put(key, JsonPrimitive(value)) }
        })
        put("geometry", geometry(feature.geometry))
    }

    private fun geometry(geometry: GeoJsonGeometry): JsonObject = when (geometry) {
        is GeoJsonGeometry.Point -> buildJsonObject {
            put("type", "Point")
            put("coordinates", coordinate(geometry.longitude, geometry.latitude))
        }

        is GeoJsonGeometry.LineString -> buildJsonObject {
            put("type", "LineString")
            put("coordinates", positions(geometry.coordinates))
        }

        is GeoJsonGeometry.MultiLineString -> buildJsonObject {
            put("type", "MultiLineString")
            put("coordinates", buildJsonArray {
                geometry.lines.forEach { line -> add(positions(line)) }
            })
        }

        is GeoJsonGeometry.Polygon -> buildJsonObject {
            put("type", "Polygon")
            put("coordinates", buildJsonArray {
                geometry.rings.forEach { ring -> add(positions(ring)) }
            })
        }
    }

    private fun positions(points: List<Pair<Double, Double>>): JsonArray = buildJsonArray {
        points.forEach { (longitude, latitude) -> add(coordinate(longitude, latitude)) }
    }

    private fun coordinate(longitude: Double, latitude: Double): JsonArray = JsonArray(
        listOf(JsonPrimitive(round(longitude)), JsonPrimitive(round(latitude))),
    )

    /** 7 位小数：约 1 厘米精度，同时把 121.54673360000001 这种尾巴切掉。 */
    private fun round(value: Double): Double =
        if (!value.isFinite()) 0.0 else Math.round(value * 10_000_000.0) / 10_000_000.0
}


