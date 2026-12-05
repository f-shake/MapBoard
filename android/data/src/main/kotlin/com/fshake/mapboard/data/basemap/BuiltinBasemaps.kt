package com.fshake.mapboard.data.basemap

import com.fshake.mapboard.domain.model.BasemapSource

/**
 * 内置底图：只有一条（用户 2026-12-05 裁决）。
 *
 * 其余底图（OSM / 谷歌 / 高德 / OpenTopoMap…）不预置，需要时用手填 URL 的自定义源，
 * 行为与内置源完全一致——这样列表里不会出现一堆“看不清是哪家、也不确定能不能用”的条目。
 */
object BuiltinBasemaps {

    const val ESRI_IMAGERY_ID: String = "esri-imagery"

    val ESRI_IMAGERY: BasemapSource = BasemapSource(
        id = ESRI_IMAGERY_ID,
        name = "ESRI影像",
        urlTemplate = "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}",
        isBuiltin = true,
    )

    val all: List<BasemapSource> = listOf(ESRI_IMAGERY)

    fun byId(id: String): BasemapSource? = all.firstOrNull { it.id == id }
}
