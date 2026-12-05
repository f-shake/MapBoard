package com.fshake.mapboard.data.basemap

import com.fshake.mapboard.domain.error.ProjectError
import com.fshake.mapboard.domain.model.BasemapKind
import com.fshake.mapboard.domain.model.BasemapRef
import com.fshake.mapboard.domain.model.BasemapSource
import com.fshake.mapboard.domain.model.MapSettings
import com.fshake.mapboard.domain.tiles.TileUrlTemplate
import javax.inject.Inject

/**
 * 内置源与自定义源的合并目录，以及自定义源的校验与 id 生成。
 *
 * 纯逻辑（不碰文件、不碰 Esri），目录顺序：内置在前，自定义按保存顺序在后。
 */
class BasemapCatalog @Inject constructor() {

    fun catalog(settings: MapSettings): List<BasemapSource> =
        BuiltinBasemaps.all + settings.customBasemaps.map { it.toSource() }

    /**
     * 解析当前选中项。选中的自定义源被删掉、或 id 根本不存在时回落到内置源——
     * 界面因此永远有一张底图可用，不需要处理“底图为空”的分支。
     */
    fun resolve(settings: MapSettings): BasemapSource {
        val ref = settings.selectedBasemap
        val found = when (ref.kind) {
            BasemapKind.Builtin -> BuiltinBasemaps.byId(ref.id)
            BasemapKind.Custom -> settings.customBasemaps.firstOrNull { it.id == ref.id }?.toSource()
        }
        return found ?: BuiltinBasemaps.ESRI_IMAGERY
    }

    /** 校验自定义源；null 表示可用。 */
    fun validate(name: String, urlTemplate: String): ProjectError? = when {
        name.isBlank() -> ProjectError.CustomBasemapInvalid("请填写名称")
        TileUrlTemplate.parse(urlTemplate) == null ->
            ProjectError.CustomBasemapInvalid("地址里必须包含 {x}、{y}、{z} 三个占位符")

        else -> null
    }

    /**
     * 下一个自定义 id：`custom-N`，取已有 N 的最大值 +1。
     * 删除后不复用，否则新源的缓存目录会撞上老源的瓦片。
     */
    fun nextCustomId(settings: MapSettings): String {
        val max = settings.customBasemaps
            .mapNotNull { CUSTOM_ID.matchEntire(it.id)?.groupValues?.get(1)?.toIntOrNull() }
            .maxOrNull()
            ?: 0
        return "custom-${max + 1}"
    }

    fun refFor(source: BasemapSource): BasemapRef =
        BasemapRef(if (source.isBuiltin) BasemapKind.Builtin else BasemapKind.Custom, source.id)

    private companion object {
        val CUSTOM_ID = Regex("custom-(\\d+)")
    }
}
