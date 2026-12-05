package com.fshake.mapboard.data.project

import com.fshake.mapboard.contract.layers.MapViewExtent
import com.fshake.mapboard.data.util.AtomicFile
import com.fshake.mapboard.domain.prefs.LayerPrefs
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import timber.log.Timber

/**
 * `files/prefs/layer-prefs.json` 的读写。
 *
 * 写的时候以磁盘上原有的 JsonObject 为底再覆盖已知键，这样**未知键原样保留**——
 * 以后加字段或降级回旧版本都不会把别人的数据洗掉。
 */
class LayerPrefsStore(private val file: File) {

    fun read(): LayerPrefs {
        val root = readObject()
        if (root == null) {
            return LayerPrefs.EMPTY
        }
        val layers = (root["layers"] as? JsonObject)?.mapNotNull { (key, value) ->
            val primitive = value as? JsonPrimitive ?: return@mapNotNull null
            primitive.booleanOrNull?.let { key to it }
        }?.toMap().orEmpty()
        // v2 起默认“全部展开”。旧文件里只记“哪些组展开过”，语义与新的默认相反
        // （没记的都算收起），所以 v1 的 groups 一律丢弃，让升级后的第一次打开是全部展开
        val version = (root["version"] as? JsonPrimitive)?.intOrNull ?: 1
        val groups = if (version < 2) {
            emptySet()
        } else {
            (root["groups"] as? JsonObject)?.mapNotNull { (key, value) ->
                val primitive = value as? JsonPrimitive ?: return@mapNotNull null
                if (primitive.booleanOrNull == true) key else null
            }?.toSet().orEmpty()
        }
        return LayerPrefs(
            layers = layers,
            expandedGroups = groups,
            viewpoint = readViewpoint(root["viewpoint"]),
            selectedIndex = (root["selectedIndex"] as? JsonPrimitive)?.intOrNull ?: -1,
            selectedLayerId = (root["selectedLayerId"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() },
        )
    }

    fun write(prefs: LayerPrefs) {
        val merged = readObject()?.toMutableMap() ?: mutableMapOf()
        val layers = buildJsonObject {
            prefs.layers.forEach { (key, visible) -> put(key, visible) }
        }
        val groups = buildJsonObject {
            prefs.expandedGroups.forEach { put(it, true) }
        }
        merged["version"] = JsonPrimitive(VERSION)
        merged["layers"] = layers
        merged["groups"] = groups
        merged["selectedIndex"] = JsonPrimitive(prefs.selectedIndex)
        prefs.selectedLayerId?.let { merged["selectedLayerId"] = JsonPrimitive(it) }
        prefs.viewpoint?.let { merged["viewpoint"] = viewpointJson(it) } ?: merged.remove("viewpoint")
        AtomicFile.writeText(file, JsonObject(merged).toString())
    }

    private fun readObject(): JsonObject? {
        if (!file.isFile) {
            return null
        }
        return try {
            Json.parseToJsonElement(file.readText(Charsets.UTF_8)) as? JsonObject
        } catch (e: Exception) {
            Timber.w(e, "偏好文件损坏，按空偏好处理：%s", file.absolutePath)
            null
        }
    }

    private fun readViewpoint(element: JsonElement?): MapViewExtent? {
        val obj = element as? JsonObject ?: return null
        fun double(key: String): Double? =
            (obj[key] as? JsonPrimitive)?.content?.toDoubleOrNull()

        fun int(key: String): Int? =
            (obj[key] as? JsonPrimitive)?.content?.toDoubleOrNull()?.toInt()

        val xmin = double("xmin") ?: return null
        val ymin = double("ymin") ?: return null
        val xmax = double("xmax") ?: return null
        val ymax = double("ymax") ?: return null
        val wkid = int("wkid") ?: return null
        return MapViewExtent(xmin, ymin, xmax, ymax, wkid, int("latestWkid"))
    }

    private fun viewpointJson(extent: MapViewExtent): JsonObject = buildJsonObject {
        put("xmin", extent.xmin)
        put("ymin", extent.ymin)
        put("xmax", extent.xmax)
        put("ymax", extent.ymax)
        put("wkid", extent.wkid)
        extent.latestWkid?.let { put("latestWkid", it) }
    }

    private companion object {
        /** 2：groups 的语义从“哪些展开”变成“默认全展开，只记显式展开过的”。 */
        const val VERSION = 2
    }
}
