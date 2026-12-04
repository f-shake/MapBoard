package com.fshake.mapboard.contract.gpx

import java.time.Duration
import java.time.Instant

/**
 * 一份只读 GPX 文档。
 *
 * [warnings] 是解析过程中积累的非致命问题（无效时间、重复子元素等），
 * 它们不会让整份解析失败。
 */
data class GpxDocument(
    val version: String?,
    val creator: String?,
    val metadata: GpxMetadata?,
    val tracks: List<GpxTrack>,
    val warnings: List<GpxWarning> = emptyList(),
)

/** metadata 里 A1 关心的字段。 */
data class GpxMetadata(
    val name: String?,
    val description: String?,
    val time: Instant?,
    val distance: Double?,
    val duration: Duration?,
)

/** 一条轨迹。 */
data class GpxTrack(
    val name: String?,
    val description: String?,
    val segments: List<GpxSegment>,
)

/** 轨迹段；信号丢失不会新建段（与 .NET 现状一致）。 */
data class GpxSegment(val points: List<GpxPoint>)

/**
 * 一个轨迹点。
 *
 * [extensionsXml] 是 `<extensions>` 子节点的原始 XML 片段（不含外层 `<extensions>`）。
 * A1 不做“扩展键字典”，这样既不复制 .NET 的套娃 + 无分隔拼接缺陷，也能在 A4 无损写回旧数据。
 */
data class GpxPoint(
    val latitude: Double,
    val longitude: Double,
    val elevation: Double?,
    val time: Instant?,
    val extensionsXml: String?,
)

/** GPX 解析的错误码。 */
enum class GpxErrorCode {
    NOT_XML,
    ROOT_NOT_GPX,
    POINT_MISSING_COORDINATE,
    INVALID_NUMBER,
    INVALID_TIME,
}

/** GPX 解析失败；[GpxErrorCode.INVALID_TIME] 不会以异常形式出现（只记警告）。 */
class GpxParseException(
    val code: GpxErrorCode,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/** GPX 解析过程中的非致命问题。 */
sealed interface GpxWarning {
    /** 时间格式无法解析，对应值置 null。 */
    data class InvalidTime(val path: String, val raw: String) : GpxWarning

    /** 其它值（如 metadata 的 duration）无法解析，对应值置 null。 */
    data class InvalidValue(val path: String, val raw: String) : GpxWarning

    /** 同名子元素重复出现，保留第一个。 */
    data class DuplicateChild(val path: String) : GpxWarning
}
