package com.fshake.mapboard.service

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * 后台定位档位：记录开始时要不要提醒用户去改权限，全看这三个分支。
 *
 * 为什么值得单测：它决定的是“弹不弹那句锁屏会断”的提示。判错成“有”，用户就永远不知道
 * 自己会在锁屏那一刻丢掉轨迹；判错成“没有”，每次开始记录都白弹一次。
 * 权限本身要 Context（只能设备测），版本与授予状态的映射在这里锁住。
 */
class TrackPermissionsTest {

    @Test
    fun `android ten and above without the grant means only while in use`() {
        assertEquals(BackgroundLocationState.WHILE_IN_USE, backgroundLocationState(29, false))
        assertEquals(
            BackgroundLocationState.WHILE_IN_USE,
            backgroundLocationState(36, false),
            "Android 16 上没给后台权限，就是“仅在使用时”，锁屏后小米会掐定位",
        )
    }

    @Test
    fun `granting background location reports always`() {
        assertEquals(BackgroundLocationState.ALWAYS, backgroundLocationState(29, true))
        assertEquals(BackgroundLocationState.ALWAYS, backgroundLocationState(36, true))
    }

    @Test
    fun `before android ten the switch does not exist`() {
        // 8.0/9.0 没有“始终允许”这一档：不该因此弹提示，后台定位本来也不受前台限制
        assertEquals(BackgroundLocationState.UNSUPPORTED, backgroundLocationState(28, false))
        assertEquals(BackgroundLocationState.UNSUPPORTED, backgroundLocationState(28, true))
        assertEquals(BackgroundLocationState.UNSUPPORTED, backgroundLocationState(26, false))
    }
}
