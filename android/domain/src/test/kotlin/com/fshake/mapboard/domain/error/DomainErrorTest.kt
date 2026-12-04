package com.fshake.mapboard.domain.error

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * 领域错误的纯 JVM 单测：错误码是日志与后续统计的口径，改动必须显式。
 */
class DomainErrorTest {
    @Test
    fun codesAreStable() {
        assertEquals("config.corrupt", DomainError.ConfigCorrupt().code)
        assertEquals("package.invalid", DomainError.PackageInvalid("地图包无法导入").code)
        assertEquals("gpx.invalid", DomainError.GpxInvalid().code)
        assertEquals("io", DomainError.Io().code)
        assertEquals("unknown", DomainError.Unknown().code)
    }

    @Test
    fun packageInvalidKeepsUserMessage() {
        val message = "地图包“a.mbmpkg”无法导入：文件不存在"

        val error = DomainError.PackageInvalid(message)

        assertEquals(message, error.userMessage)
        assertEquals(null, error.detail)
    }
}
