package com.fshake.mapboard.data.track

import java.io.File
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 传感器流取消的源码守卫。
 *
 * 2026-12-07 小米14 的 `mapboard.log` 里 `GNSS 状态流中断`/`气压流中断` 各出现 19 次，
 * 堆栈全是 `n1 was cancelled`：`startSensors()` 当时用 `runCatching` 包 collect，把停记时的
 * 正常取消当成失败记了 W，还带整段堆栈。行为上没坏（协程本来就结束了），但它让日志每天多出
 * 几十条“假故障”，真出问题时反而被淹没。
 *
 * 守卫只钉两条：不用 `runCatching` 包传感器 collect；两条流都显式重抛 CancellationException。
 * 为什么扫源码不跑行为：取消时机与日志树都要真机才复现，而这里守的是“删一行就复发”的写法。
 */
class SensorCancellationGuardTest {

    private val repository: File = source(
        "data/src/main/kotlin/com/fshake/mapboard/data/track/TrackRepositoryImpl.kt",
    )

    /** 从工作目录往上找源码：Gradle 单测的 workdir 通常是模块目录（`android/data`）。 */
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

    /** 取某个成员函数的源码：从签名到下一个同级 `fun` 为止（类的成员都是四空格缩进）。 */
    private fun functionBody(text: String, signature: String): String {
        val start = text.indexOf("fun $signature")
        assertTrue(start >= 0, "找不到函数 $signature：函数改名的话这条守卫要跟着改")
        val next = Regex("(?m)^    (?:[a-z]+ )*fun ").find(text, start + 1)
        return text.substring(start, next?.range?.first ?: text.length)
    }

    @Test
    fun sensorCollectsRethrowCancellationInsteadOfLoggingIt() {
        val body = functionBody(repository.readText(Charsets.UTF_8), "startSensors(")
        // 注释里会提到“不能用 runCatching”，先把行注释剔掉再查代码
        val code = body.lines()
            .filterNot { it.trimStart().startsWith("//") }
            .joinToString("\n")

        assertTrue(
            !code.contains("runCatching"),
            "startSensors() 又用 runCatching 包 collect 了：停记时的正常取消会被记成“流中断”",
        )
        val rethrows = code.split("catch (e: CancellationException)").size - 1
        assertTrue(
            rethrows >= 2,
            "GNSS 与气压两条流都要显式重抛 CancellationException，实际只有 $rethrows 处",
        )
    }
}
