package com.fshake.mapboard.domain.model

/**
 * 底图来源：内置（只读）或用户自定义（可删）。
 *
 * [urlTemplate] 用 `{x}`/`{y}`/`{z}` 三个占位符，`{z}/{y}/{x}` 这种“行在前”的写法同样合法；
 * 校验由 [com.fshake.mapboard.domain.tiles.TileTemplate] 负责，这里只装数据。
 */
data class BasemapSource(
    val id: String,
    val name: String,
    val urlTemplate: String,
    val isBuiltin: Boolean,
) {
    /** 缓存目录名直接用 id：稳定、无特殊字符，删源时能一次删干净。 */
    val cacheKey: String get() = id
}

/** 一份自定义底图的持久化形态（设置文件里就是这三列）。 */
data class CustomBasemap(
    val id: String,
    val name: String,
    val urlTemplate: String,
) {
    fun toSource(): BasemapSource = BasemapSource(id = id, name = name, urlTemplate = urlTemplate, isBuiltin = false)
}

/** 当前选中的底图引用；[kind] 决定去内置表还是自定义表里找。 */
data class BasemapRef(
    val kind: BasemapKind,
    val id: String,
) {
    companion object {
        val DEFAULT: BasemapRef = BasemapRef(kind = BasemapKind.Builtin, id = "esri-imagery")
    }
}

enum class BasemapKind {
    Builtin,
    Custom,
}
