package com.fshake.mapboard.domain.error

import com.fshake.mapboard.contract.gpx.GpxParseException
import com.fshake.mapboard.contract.layers.LayersDecodeException
import com.fshake.mapboard.contract.pkg.PackageInspectionException

/**
 * 契约层错误到领域错误的映射。
 *
 * 契约层只产出错误码与中文文案，用例层只认 [DomainError]；两边在这里对接，
 * 这样 A2 的用例不必 import :contract。文案原样保留，A2 的导入失败提示直接复用。
 */
object ContractErrorMapping {
    /** layers.json 解码失败 → 配置损坏。 */
    fun fromLayers(error: LayersDecodeException): DomainError =
        DomainError.ConfigCorrupt(detail = error.userMessage())

    /** 地图包检查失败 → 地图包非法，保留契约层生成的中文文案。 */
    fun fromPackage(error: PackageInspectionException): DomainError =
        DomainError.PackageInvalid(
            userMessage = error.userMessage(),
            detail = error.code.name,
        )

    /** GPX 解析失败 → GPX 非法；INVALID_TIME 不会走到这里（只记警告）。 */
    fun fromGpx(error: GpxParseException): DomainError =
        DomainError.GpxInvalid(detail = error.message)
}
