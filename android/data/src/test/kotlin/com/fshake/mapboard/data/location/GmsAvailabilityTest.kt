package com.fshake.mapboard.data.location

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Play 服务的可用性判定。
 *
 * 真实判定要碰 `GoogleApiAvailability`（AAR 里的类，JVM 测试进程里引用它会连带加载
 * 一堆 Android 类型），所以只测“状态码 → 可用不可用”这一段纯逻辑。
 */
class GmsAvailabilityTest {

    @Test
    fun `available on success`() {
        assertTrue(isPlayServicesUsable(PLAY_SERVICES_SUCCESS_CODE))
    }

    @Test
    fun `unavailable when service needs update`() {
        // ConnectionResult.SERVICE_VERSION_UPDATE_REQUIRED = 2
        assertFalse(isPlayServicesUsable(2))
    }

    @Test
    fun `unavailable when service is disabled or missing`() {
        // ConnectionResult.SERVICE_DISABLED = 3、SERVICE_MISSING = 1
        assertFalse(isPlayServicesUsable(3))
        assertFalse(isPlayServicesUsable(1))
    }

    @Test
    fun `unavailable on arbitrary non-zero codes`() {
        // 兜底：任何非 SUCCESS 的码都不该被当成可用（含将来新增的错误码）
        assertFalse(isPlayServicesUsable(-1))
        assertFalse(isPlayServicesUsable(99))
    }
}
