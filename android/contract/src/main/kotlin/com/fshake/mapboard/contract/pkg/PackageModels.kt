package com.fshake.mapboard.contract.pkg

/** .mbmpkg 检查的错误码，顺序即校验顺序（UNSAFE_ENTRY 是 A1 新增的防御项）。 */
enum class PackageErrorCode {
    NOT_FOUND,
    EMPTY,
    NOT_ZIP,
    MISSING_LAYERS_JSON,
    LAYERS_UNREADABLE,
    BLANK_LAYER_NAME,
    DUPLICATE_LAYER_NAME,
    MISSING_DATA_SOURCE,
    UNSAFE_ENTRY,
}

/**
 * .mbmpkg 检查失败。
 *
 * [packageName] 用文件名（不含目录），与 .NET `PackageInspection` 的文案一致。
 * [userMessage] 与 .NET 逐字一致（模板见计划 §7.3），A2 的导入界面直接复用。
 */
class PackageInspectionException(
    val code: PackageErrorCode,
    val packageName: String,
    val detail: String? = null,
    cause: Throwable? = null,
    val layerName: String? = null,
    val entryName: String? = null,
) : Exception(
    "地图包“$packageName”检查失败（${code.name}）" +
        (detail?.let { "：$it" } ?: "") +
        (layerName?.let { "，图层：$it" } ?: "") +
        (entryName?.let { "，条目：$it" } ?: ""),
    cause,
) {

    /** 计划 §7.3 的文案模板。 */
    fun userMessage(): String = when (code) {
        PackageErrorCode.NOT_FOUND -> "地图包“$packageName”无法导入：文件不存在"
        PackageErrorCode.EMPTY -> "地图包“$packageName”无法导入：文件为空"
        PackageErrorCode.NOT_ZIP -> "地图包“$packageName”无法导入：压缩包已损坏（${detail.orEmpty()}）"
        PackageErrorCode.MISSING_LAYERS_JSON -> "地图包“$packageName”无法导入：缺少图层配置文件 layers.json"
        PackageErrorCode.LAYERS_UNREADABLE -> "地图包“$packageName”无法导入：图层配置文件无法解析（${detail.orEmpty()}）"
        PackageErrorCode.BLANK_LAYER_NAME -> "地图包“$packageName”无法导入：存在没有名称的图层"
        PackageErrorCode.DUPLICATE_LAYER_NAME -> "地图包“$packageName”无法导入：存在重复的图层名“${layerName.orEmpty()}”"
        PackageErrorCode.MISSING_DATA_SOURCE ->
            "地图包“$packageName”无法导入：图层“${layerName.orEmpty()}”缺少数据源（.geodatabase 或 .shp）"
        PackageErrorCode.UNSAFE_ENTRY -> "地图包“$packageName”无法导入：压缩包内路径不安全（${entryName.orEmpty()}）"
    }
}

/** 通过检查的地图包内容摘要（A1 不解包，只给 A2 提供只读入口）。 */
data class PackageContents(
    val entryNames: List<String>,
    val layersJsonBytes: ByteArray,
    val hasGeodatabase: Boolean,
    val shapefileBaseNames: Set<String>,
)

/** 检查结果。 */
sealed interface PackageInspectionResult {
    data class Valid(val contents: PackageContents) : PackageInspectionResult
    data class Invalid(val error: PackageInspectionException) : PackageInspectionResult
}
