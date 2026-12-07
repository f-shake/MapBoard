package com.fshake.mapboard.service

import java.io.File
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 后台定位这条链路的源码守卫。
 *
 * 2026-12-07 设备实测：轨迹记录开始五秒后锁屏，小米把它判成后台进程，SSRU 把定位注册整组
 * 摘掉，三分钟只记下 2 米；亮屏那一刻才 restore。根因是应用只声明了“仅在使用时”——
 * 澎湃OS 白皮书 §4.8.3.4.2 写得很直白：仅在使用中允许 = 后台进程访问会被拒绝。
 *
 * 这条链路由五处拼成，缺一处就等于没修：清单里的权限、权限档位判定、开始记录时的引导、
 * 设置页里能看到并改、以及气泡上“定位已 N 秒未更新”的实时告警。靠人盯一定会漏，
 * 所以扫源码把它钉住。
 */
class BackgroundLocationGuardTest {

    private fun source(vararg candidates: String): File =
        candidates.map(::File).firstOrNull { it.isFile }
            ?: error("找不到文件：${candidates.toList()}，工作目录是 ${File(".").absolutePath}")

    private val manifest: File get() = source(
        "src/main/AndroidManifest.xml",
        "android/app/src/main/AndroidManifest.xml",
        "app/src/main/AndroidManifest.xml",
    )

    @Test
    fun `manifest declares background location`() {
        val text = manifest.readText()

        assertTrue(
            text.contains("android.permission.ACCESS_BACKGROUND_LOCATION"),
            "清单里没有 ACCESS_BACKGROUND_LOCATION：系统里根本不会出现“始终允许”，用户没得改",
        )
    }

    @Test
    fun `map screen sends the user to system settings when only while in use`() {
        val text = source(
            "src/main/kotlin/com/fshake/mapboard/ui/map/MapScreen.kt",
            "android/app/src/main/kotlin/com/fshake/mapboard/ui/map/MapScreen.kt",
            "app/src/main/kotlin/com/fshake/mapboard/ui/map/MapScreen.kt",
        ).readText()

        assertTrue(
            text.contains("BackgroundLocationState.WHILE_IN_USE"),
            "地图页没有判断“仅在使用时”这一档：锁屏后轨迹会断而用户毫无察觉",
        )
        assertTrue(
            text.contains("R.string.track_background_body"),
            "地图页没有那句说明后果的文案",
        )
        assertTrue(
            text.contains("TrackPermissions.openAppSettings(context)"),
            "提示里没有“去设置”：Android 11 起后台定位只能去应用详情页改，没有入口等于没提示",
        )
        // 上面那条只看“文件里有没有这个调用”，而 MapScreen 另一处错误框里也有它（复核指出：
        // 把说明框删了照样绿）。下面三条才盯住本次增量的关键行为：被拒要置位、说明框要渲染、
        // 续记入口不能再绕开门禁直接调 resumeTrack。
        assertTrue(
            text.contains("showBackgroundNotice = true"),
            "后台定位被拒后没有置位说明框：用户只会看到记录悄悄断掉",
        )
        assertTrue(
            text.contains("if (showBackgroundNotice"),
            "说明框没有被渲染出来：只留字符串等于死代码",
        )
        assertTrue(
            !text.contains("trackViewModel::resumeTrack"),
            "续记入口又被直接接到 resumeTrack 了：那条路绕开权限门禁，小米上照样会在锁屏后断",
        )
    }

    @Test
    fun `settings show the background location state`() {
        val text = source(
            "src/main/kotlin/com/fshake/mapboard/ui/settings/SettingsScreen.kt",
            "android/app/src/main/kotlin/com/fshake/mapboard/ui/settings/SettingsScreen.kt",
            "app/src/main/kotlin/com/fshake/mapboard/ui/settings/SettingsScreen.kt",
        ).readText()

        assertTrue(
            // 带右括号：`settings_background_location` 是 `_desc` 的前缀，不带边界的话
            // 只留副标题也能过，与“设置页没有这一行”的断言说明不符（复核指出）
            text.contains("R.string.settings_background_location)"),
            "设置页没有“后台定位”这一行：用户改完权限也看不到自己处在哪一档",
        )
        assertTrue(
            text.contains("TrackPermissions.backgroundState(context)"),
            "设置页没有读权限档位：那一行只会显示一个写死的值",
        )
    }

    @Test
    fun `bubble reports a stale fix`() {
        val text = source(
            "src/main/kotlin/com/fshake/mapboard/ui/track/TrackBubble.kt",
            "android/app/src/main/kotlin/com/fshake/mapboard/ui/track/TrackBubble.kt",
            "app/src/main/kotlin/com/fshake/mapboard/ui/track/TrackBubble.kt",
        ).readText()

        assertTrue(
            text.contains("R.string.track_fix_stale"),
            "气泡不显示“定位已 N 秒未更新”：里程不动时用户分不清是没走还是定位被掐了",
        )
    }

    @Test
    fun `location source rebuilds the registration when nothing arrives`() {
        val text = source(
            "android/data/src/main/kotlin/com/fshake/mapboard/data/location/AndroidLocationSource.kt",
            "../data/src/main/kotlin/com/fshake/mapboard/data/location/AndroidLocationSource.kt",
            "data/src/main/kotlin/com/fshake/mapboard/data/location/AndroidLocationSource.kt",
        ).readText()

        assertTrue(
            text.contains("STALE_TIMEOUT_MS"),
            "定位源里没有“多久没有采样”的时长常量：系统把注册摘掉后，应用会一直等下去",
        )
        assertTrue(
            text.contains("close(LocationStaleException"),
            "判定成陈旧之后必须结束这条流，否则 retryWhen 不会重新订阅、也就不会重新注册",
        )
        assertTrue(
            text.contains("is LocationStaleException"),
            "retryWhen 没有处理陈旧的流：流一结束就永久停了，重新注册永远等不到",
        )
    }
}
