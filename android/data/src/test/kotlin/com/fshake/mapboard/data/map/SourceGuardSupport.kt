package com.fshake.mapboard.data.map

import java.io.File
import org.junit.jupiter.api.Assertions.assertTrue

/**
 * 源码守卫共用的取文件与函数体工具。
 *
 * 抽出来是因为两个守卫（叠加层所有权、视点恢复）本来就一模一样地各抄了一份：切分边界一旦
 * 各改各的，守卫会悄悄失真。这里保持 `functionBody` 的语义不变——从签名到下一个 4 空格缩进
 * 的顶层 `fun` 为止。
 */
internal object SourceGuardSupport {

    /**
     * 从工作目录往上找源码文件：Gradle 单测的 workdir 通常是模块目录（`android/data`），
     * IDE 里可能是 `android` 或仓库根，三种都要认。
     */
    fun source(relativePath: String): File {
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

    /** 顶层函数的起点：允许 `suspend` / `private` / `internal` 前缀。 */
    private val topLevelFun = Regex("(?m)^    (?:suspend )?(?:private |internal )?fun ")

    /**
     * 取某个顶层函数的源码：从签名到下一个顶层 `fun` 为止。
     *
     * 边界不能只找 `\n    fun `——`showTrack`、`appendTrackPoint` 前面是 `suspend fun`，
     * 漏掉它们就会把两个函数算进前一个函数的“函数体”，断言随之失真。
     */
    fun functionBody(text: String, signature: String): String {
        val start = text.indexOf("fun $signature")
        assertTrue(start >= 0, "找不到函数 $signature：函数改名的话这条守卫要跟着改")
        val end = topLevelFun.find(text, start + 1)?.range?.first ?: text.length
        return text.substring(start, end)
    }
}
