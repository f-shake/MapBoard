package com.fshake.mapboard.data.settings

import com.fshake.mapboard.data.util.AtomicFile
import com.fshake.mapboard.domain.model.BasemapKind
import com.fshake.mapboard.domain.model.BasemapRef
import com.fshake.mapboard.domain.model.CustomBasemap
import com.fshake.mapboard.domain.model.MapSettings
import com.fshake.mapboard.domain.model.SpeedUnit
import com.fshake.mapboard.domain.tiles.TileUrlTemplate
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import timber.log.Timber

/**
 * `files/prefs/settings.json` 的读写。
 *
 * 非法值一律回落默认并记警告（手改坏一个数字不该让 App 起不来）。
 * 与偏好一样，写的时候保留未知键。
 */
class SettingsStore(private val file: File) {

    fun read(): MapSettings {
        val root = readObject() ?: return MapSettings.DEFAULT
        return MapSettings(
            canRotate = bool(root, "canRotate") ?: MapSettings.DEFAULT.canRotate,
            showScaleBar = bool(root, "showScaleBar") ?: MapSettings.DEFAULT.showScaleBar,
            tileCacheEnabled = bool(root, "tileCacheEnabled") ?: MapSettings.DEFAULT.tileCacheEnabled,
            tileCacheLimitMb = int(root, "tileCacheLimitMb")
                ?.takeIf { it > 0 }
                ?: MapSettings.DEFAULT.tileCacheLimitMb,
            maxScale = double(root, "maxScale")
                ?.takeIf { it in MapSettings.MAX_SCALE_RANGE }
                ?: MapSettings.DEFAULT.maxScale,
            selectedBasemap = readBasemap(root["selectedBasemap"]) ?: BasemapRef.DEFAULT,
            customBasemaps = readCustom(root["customBasemaps"]),
            onlyHighAccuracySource = bool(root, "onlyHighAccuracySource")
                ?: MapSettings.DEFAULT.onlyHighAccuracySource,
            speedUnit = when ((root["speedUnit"] as? JsonPrimitive)?.content) {
                "mps" -> SpeedUnit.METERS_PER_SECOND
                else -> MapSettings.DEFAULT.speedUnit
            },
            snappingEnabled = bool(root, "snappingEnabled") ?: MapSettings.DEFAULT.snappingEnabled,
            expandedGroups = stringSet(root["expandedGroups"]) ?: MapSettings.DEFAULT.expandedGroups,
            layersGrouped = bool(root, "layersGrouped") ?: MapSettings.DEFAULT.layersGrouped,
            keepScreenOn = bool(root, "keepScreenOn") ?: MapSettings.DEFAULT.keepScreenOn,
            exitWhenBackgrounded = bool(root, "exitWhenBackgrounded")
                ?: MapSettings.DEFAULT.exitWhenBackgrounded,
            // 三个数值项都夹进合法区间：手改成 999 会让采点永远不落库，那比“按默认值跑”糟得多
            minRecordDistanceMeters = int(root, "minRecordDistanceMeters")
                ?.takeIf { it in MapSettings.MIN_RECORD_DISTANCE_RANGE }
                ?: MapSettings.DEFAULT.minRecordDistanceMeters,
            minRecordIntervalSeconds = int(root, "minRecordIntervalSeconds")
                ?.takeIf { it in MapSettings.MIN_RECORD_INTERVAL_RANGE }
                ?: MapSettings.DEFAULT.minRecordIntervalSeconds,
            notificationIntervalSeconds = int(root, "notificationIntervalSeconds")
                ?.takeIf { it in MapSettings.NOTIFICATION_INTERVAL_RANGE }
                ?: MapSettings.DEFAULT.notificationIntervalSeconds,
            useGoogleFusedLocation = bool(root, "useGoogleFusedLocation")
                ?: MapSettings.DEFAULT.useGoogleFusedLocation,
        )
    }

    fun write(settings: MapSettings) {
        val merged = readObject()?.toMutableMap() ?: mutableMapOf()
        merged["version"] = JsonPrimitive(VERSION)
        merged["canRotate"] = JsonPrimitive(settings.canRotate)
        merged["showScaleBar"] = JsonPrimitive(settings.showScaleBar)
        merged["tileCacheEnabled"] = JsonPrimitive(settings.tileCacheEnabled)
        merged["tileCacheLimitMb"] = JsonPrimitive(settings.tileCacheLimitMb)
        merged["maxScale"] = JsonPrimitive(settings.maxScale)
        merged["onlyHighAccuracySource"] = JsonPrimitive(settings.onlyHighAccuracySource)
        merged["snappingEnabled"] = JsonPrimitive(settings.snappingEnabled)
        merged["layersGrouped"] = JsonPrimitive(settings.layersGrouped)
        merged["keepScreenOn"] = JsonPrimitive(settings.keepScreenOn)
        merged["exitWhenBackgrounded"] = JsonPrimitive(settings.exitWhenBackgrounded)
        merged["minRecordDistanceMeters"] = JsonPrimitive(settings.minRecordDistanceMeters)
        merged["minRecordIntervalSeconds"] = JsonPrimitive(settings.minRecordIntervalSeconds)
        merged["notificationIntervalSeconds"] = JsonPrimitive(settings.notificationIntervalSeconds)
        merged["useGoogleFusedLocation"] = JsonPrimitive(settings.useGoogleFusedLocation)
        merged["expandedGroups"] = buildJsonArray {
            settings.expandedGroups.forEach { add(JsonPrimitive(it)) }
        }
        merged["speedUnit"] = JsonPrimitive(
            if (settings.speedUnit == SpeedUnit.METERS_PER_SECOND) "mps" else "kmh",
        )
        merged["selectedBasemap"] = buildJsonObject {
            put("kind", if (settings.selectedBasemap.kind == BasemapKind.Builtin) "builtin" else "custom")
            put("id", settings.selectedBasemap.id)
        }
        merged["customBasemaps"] = buildJsonArray {
            settings.customBasemaps.forEach { custom ->
                add(
                    buildJsonObject {
                        put("id", custom.id)
                        put("name", custom.name)
                        put("urlTemplate", custom.urlTemplate)
                    },
                )
            }
        }
        AtomicFile.writeText(file, JsonObject(merged).toString())
    }

    private fun readObject(): JsonObject? {
        if (!file.isFile) {
            return null
        }
        return try {
            Json.parseToJsonElement(file.readText(Charsets.UTF_8)) as? JsonObject
        } catch (e: Exception) {
            Timber.w(e, "设置文件损坏，按默认设置处理：%s", file.absolutePath)
            null
        }
    }

    private fun readBasemap(element: kotlinx.serialization.json.JsonElement?): BasemapRef? {
        val obj = element as? JsonObject ?: return null
        val id = (obj["id"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() } ?: return null
        val kind = when ((obj["kind"] as? JsonPrimitive)?.content) {
            "custom" -> BasemapKind.Custom
            else -> BasemapKind.Builtin
        }
        return BasemapRef(kind, id)
    }

    private fun readCustom(element: kotlinx.serialization.json.JsonElement?): List<CustomBasemap> {
        val array = element as? JsonArray ?: return emptyList()
        return array.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val id = (obj["id"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val name = (obj["name"] as? JsonPrimitive)?.content.orEmpty()
            val url = (obj["urlTemplate"] as? JsonPrimitive)?.content.orEmpty()
            if (name.isBlank() || url.isBlank()) {
                return@mapNotNull null
            }
            // 与 XyzTiledLayerFactory 用同一个解析器：缺占位符的源在这里就丢掉。
            // 留到建图层时才发现，抛出的异常会把启动路径炸掉。
            if (TileUrlTemplate.parse(url) == null) {
                Timber.w("自定义底图源的地址模板无效，已忽略：%s（%s）", name, url)
                return@mapNotNull null
            }
            CustomBasemap(id = id, name = name, urlTemplate = url)
        }
    }

    private fun bool(root: JsonObject, key: String): Boolean? =
        (root[key] as? JsonPrimitive)?.booleanOrNull

    private fun int(root: JsonObject, key: String): Int? =
        (root[key] as? JsonPrimitive)?.intOrNull

    private fun double(root: JsonObject, key: String): Double? =
        (root[key] as? JsonPrimitive)?.content?.toDoubleOrNull()

    /** 字符串数组；缺键或元素不是字符串时返回 null（按“没存过”处理）。 */
    private fun stringSet(element: kotlinx.serialization.json.JsonElement?): Set<String>? {
        val array = element as? JsonArray ?: return null
        return array.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }.toSet()
    }

    private companion object {
        const val VERSION = 1
    }
}
