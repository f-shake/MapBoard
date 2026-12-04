package com.fshake.mapboard.domain.error

import com.fshake.mapboard.contract.gpx.GpxErrorCode
import com.fshake.mapboard.contract.gpx.GpxParseException
import com.fshake.mapboard.contract.layers.LayersDecodeException
import com.fshake.mapboard.contract.layers.LayersErrorCode
import com.fshake.mapboard.contract.pkg.PackageErrorCode
import com.fshake.mapboard.contract.pkg.PackageInspectionException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 契约错误到领域错误的映射：错误码稳定，中文文案原样透传。
 */
class ContractErrorMappingTest {
    @Test
    fun layersCorruptMapsToConfigCorrupt() {
        val error = LayersDecodeException(
            code = LayersErrorCode.LAYERS_IS_NULL,
            message = "Layers is null",
            path = "layers.json",
        )

        val mapped = ContractErrorMapping.fromLayers(error)

        assertTrue(mapped is DomainError.ConfigCorrupt, "应映射为 ConfigCorrupt，实际为 ${mapped::class.simpleName}")
        assertEquals("config.corrupt", mapped.code)
    }

    @Test
    fun packageInvalidMapsToPackageInvalid() {
        val error = PackageInspectionException(
            code = PackageErrorCode.MISSING_LAYERS_JSON,
            packageName = "a.mbmpkg",
        )

        val mapped = ContractErrorMapping.fromPackage(error)

        assertTrue(mapped is DomainError.PackageInvalid, "应映射为 PackageInvalid，实际为 ${mapped::class.simpleName}")
        val packageError = mapped as DomainError.PackageInvalid
        assertEquals("package.invalid", packageError.code)
        assertEquals("地图包“a.mbmpkg”无法导入：缺少图层配置文件 layers.json", packageError.userMessage)
        assertEquals("MISSING_LAYERS_JSON", packageError.detail)
    }

    @Test
    fun gpxInvalidMapsToGpxInvalid() {
        val error = GpxParseException(
            code = GpxErrorCode.ROOT_NOT_GPX,
            message = "根元素不是 gpx（实际为 kml）",
        )

        val mapped = ContractErrorMapping.fromGpx(error)

        assertTrue(mapped is DomainError.GpxInvalid, "应映射为 GpxInvalid，实际为 ${mapped::class.simpleName}")
        assertEquals("gpx.invalid", mapped.code)
        assertEquals("根元素不是 gpx（实际为 kml）", mapped.detail)
    }
}
