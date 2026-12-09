package com.fshake.mapboard.data.map

import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 蓝点亮屏恢复的源码守卫。
 *
 * 2026-12-09 的小米14 实测：记录中锁屏，轨迹照常画到最新，亮屏后蓝点却停在熄屏那一刻的位置，
 * 要走几步才跟上。根因是熄屏只暂停地图渲染，恢复后没有任何代码重新拉起蓝点。这条守卫锁住
 * 修复的三件事：亮屏时确实会调用、重启的是数据源、跟随模式会被还原。
 *
 * 守源码而不是行为，是因为这段逻辑全在 Esri 的显示层，JVM 单测拿不到 `LocationDisplay`；
 * 与 `LocationSymbolSourceGuardTest`、`OverlayOwnershipGuardTest` 同一条先例。辅助函数与
 * 后者同款、各自独立：两个测试文件的职责不同，不为几行查找逻辑抽公共工具类。
 */
class LocationRefreshSourceGuardTest {

    private val runtime: File = source("data/src/main/kotlin/com/fshake/mapboard/data/map/MapRuntime.kt")
    private val screen: File = source("app/src/main/kotlin/com/fshake/mapboard/ui/map/MapScreen.kt")

    /**
     * 从工作目录往上找源码文件：Gradle 单测的 workdir 通常是模块目录（`android/data`），
     * IDE 里可能是 `android` 或仓库根，三种都要认。
     */
    private fun source(relativePath: String): File {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            val candidates = listOf(
                File(dir, "android/$relativePath"),
                File(dir, relativePath),
                File(dir, relativePath.substringAfter('/')),
            )
            candidates.firstOrNull { it.isFile }?.let { return it }
            dir = dir.parentFile
        }
        error("找不到 $relativePath（从 ${File(".").absolutePath} 往上找）")
    }

    /** 取某个函数的源码：从签名到下一个顶层 `fun` 为止（与 OverlayOwnershipGuardTest 同款）。 */
    private fun functionBody(text: String, signature: String): String {
        val start = text.indexOf("fun $signature")
        assertTrue(start >= 0, "找不到函数 $signature：函数改名的话这条守卫要跟着改")
        val end = Regex("(?m)^    (?:suspend )?(?:private |internal )?fun ").find(text, start + 1)?.range?.first
            ?: text.length
        return text.substring(start, end)
    }

    /**
     * 取某个 `… {` 之后配对的块内容（花括号深度扫描）。
     *
     * 比「截固定字符数」或「截到某个关键字」都稳：`ON_RESUME` 块里现在与将来都可能有嵌套 if，
     * 固定窗口会把块外代码一起算进来，关键字又会被相邻分支的位置带偏。
     */
    private fun blockBody(text: String, header: String): String {
        val start = text.indexOf(header)
        assertTrue(start >= 0, "找不到 $header：界面结构改了的话这条守卫要跟着改")
        val open = text.indexOf('{', start)
        assertTrue(open > start, "找不到 $header 的块起点")
        var depth = 0
        for (i in open until text.length) {
            when (text[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) {
                        return text.substring(open + 1, i)
                    }
                }
            }
        }
        error("找不到 $header 的块结尾")
    }

    @Test
    fun refreshRunsAtResumeTopLevel() {
        val body = blockBody(screen.readText(Charsets.UTF_8), "LifecycleEventEffect(Lifecycle.Event.ON_RESUME)")
        val call = body.lines().firstOrNull {
            it.contains("refreshLocationDisplay") && !it.trimStart().startsWith("//")
        }
        assertTrue(call != null, "ON_RESUME 里找不到 refreshLocationDisplay：亮屏后没人重新拉起蓝点")
        // 两条要同时成立：缩进 8 挡带花括号的 if，裸调用开头挡单行 if
        assertEquals(
            8,
            call!!.takeWhile { it == ' ' }.length,
            "调用必须在 ON_RESUME 块的顶层（缩进 8 空格）：包进 if/循环就只剩特定路径才刷新",
        )
        assertTrue(
            call.trimStart().startsWith("viewModel.refreshLocationDisplay"),
            "必须写成裸调用，不能挂在 if/when 的分支里：那样只有特定路径才刷新，普通亮屏不刷",
        )
    }

    @Test
    fun refreshRestartsDataSourceAndRestoresAutoPan() {
        // 重启主体在 runRefresh 里：refreshLocationDisplay 只负责排队与取消登记
        val body = functionBody(runtime.readText(Charsets.UTF_8), "runRefresh(")
        assertTrue(
            body.contains("dataSource.stop()") && body.contains("dataSource.start()"),
            "重启的必须是蓝点数据源：桥会重新收集采样流，replay 给出最后一颗，蓝点一次到位",
        )
        assertTrue(
            body.contains("setAutoPanMode(previousMode)"),
            "重启会把 autoPanMode 打回 Off，必须原样还原用户的选择",
        )
        assertTrue(
            !body.contains("runCatching"),
            "不要用 runCatching 包 stop/start：它会吞掉 CancellationException，让协程取消失灵",
        )
    }
}
