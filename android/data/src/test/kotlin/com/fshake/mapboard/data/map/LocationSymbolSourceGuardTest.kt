package com.fshake.mapboard.data.map

import java.io.File
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 蓝点符号缩放的源码守卫。
 *
 * 2026-12-06 的实测教训：A6 的“放大 1.5 倍”**从来没有生效过**——`defaultSymbol` 实际是
 * `PictureMarkerSymbol`（位图），而代码只处理 `SimpleMarkerSymbol`，`as?` 静默返回 null，
 * 界面上什么都不会变、日志里也没有痕迹，只有把 1.0 与 1.5 两版截图逐像素比才看出来。
 *
 * 这条守卫锁住修复的两个关键点：位图分支必须存在、放大结果必须打日志。
 */
class LocationSymbolSourceGuardTest {

    private val source: File = listOf(
        File("src/main/kotlin/com/fshake/mapboard/data/map/MapRuntime.kt"),
        File("android/data/src/main/kotlin/com/fshake/mapboard/data/map/MapRuntime.kt"),
        File("data/src/main/kotlin/com/fshake/mapboard/data/map/MapRuntime.kt"),
    ).firstOrNull { it.isFile }
        ?: error("找不到 MapRuntime.kt，工作目录是 ${File(".").absolutePath}")

    private val text: String by lazy { source.readText(Charsets.UTF_8) }

    @Test
    fun pictureMarkerSymbolsAreScaledExplicitly() {
        assertTrue(
            text.contains("is PictureMarkerSymbol"),
            "蓝点缩放必须处理位图符号：它们的 width/height 默认是 0，按 SimpleMarkerSymbol 处理会静默无效",
        )
        assertTrue(
            text.contains("intrinsicWidth"),
            "位图符号的尺寸只能从位图固有宽度算（再按屏幕密度换算成 dp）",
        )
    }

    @Test
    fun scalingIsLogged() {
        assertTrue(
            text.contains("定位符号（放大前）") && text.contains("定位符号（放大后）"),
            "放大前后都要打日志：没有痕迹的“静默无效”几乎无法从界面反推",
        )
    }
}
