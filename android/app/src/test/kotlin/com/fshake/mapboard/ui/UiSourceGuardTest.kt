package com.fshake.mapboard.ui

import java.io.File
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 界面源码的几条硬规则（源码守卫）。
 *
 * 这些是“设计语言”的底线，靠人盯一定会在某次赶工里破掉：
 * 1. 组件里不许自写圆角形状——圆角只有 `theme/Shape.kt` 的五档；
 * 2. 图标只许用 `Icons.Outlined`（含 `AutoMirrored.Outlined`）——混入 Filled/Rounded/Sharp
 *    会出现“同一排按钮两种笔触”，而截图评审很难逐个数；
 * 3. 图标必须经 `MbIcon` 取（尺寸与 tint 统一）——这一条靠 `MbIcon.kt` 的存在与上面两条间接保证。
 *
 * 为什么是扫源码而不是编译期检查：Kotlin 没有“禁止某个符号”的注解，写个自定义 lint 规则
 * 要维护 lint 模块；扫源码在本仓库的成本最低，破了会立刻红。
 */
class UiSourceGuardTest {

    /** 起点的几种可能：Gradle 单测的 workdir 通常是模块目录，IDE 里可能是仓库根。 */
    private val uiRoot: File = listOf(
        File("src/main/kotlin/com/fshake/mapboard/ui"),
        File("android/app/src/main/kotlin/com/fshake/mapboard/ui"),
        File("app/src/main/kotlin/com/fshake/mapboard/ui"),
    ).firstOrNull { it.isDirectory }
        ?: error("找不到 ui 源码目录，工作目录是 ${File(".").absolutePath}")

    /** `theme/` 是唯一允许定义形状与色阶的地方。 */
    private fun sources(): List<File> = uiRoot.walkTopDown()
        .filter { it.isFile && it.extension == "kt" }
        .filterNot { it.parentFile == File(uiRoot, "theme") }
        .toList()

    @Test
    fun componentsDoNotDefineTheirOwnCornerShapes() {
        val offenders = sources().filter { file ->
            file.readLines().any { line ->
                val code = line.substringBefore("//")
                code.contains("RoundedCornerShape(")
            }
        }

        assertTrue(
            offenders.isEmpty(),
            "圆角只能走 MaterialTheme.shapes（见 theme/Shape.kt），这些文件自写了形状：$offenders",
        )
    }

    @Test
    fun iconsStayInTheOutlinedFamily() {
        val forbidden = listOf(
            "Icons.Filled.",
            "Icons.Rounded.",
            "Icons.Sharp.",
            "Icons.TwoTone.",
            // `Icons.Default` 就是 Filled 的别名，`AutoMirrored.Filled` 同样是另一个家族：
            // 只列上面四条的话，换个写法就能绕过去
            "Icons.Default.",
            "Icons.AutoMirrored.Filled.",
        )
        val offenders = sources().filter { file ->
            file.readLines().any { line ->
                val code = line.substringBefore("//")
                forbidden.any { code.contains(it) }
            }
        }

        assertTrue(
            offenders.isEmpty(),
            "图标统一用 Icons.Outlined（含 AutoMirrored.Outlined），这些文件混了别的家族：$offenders",
        )
    }

    @Test
    fun everyIconGoesThroughTheSharedEntry() {
        // MbIcon 是尺寸/tint 的唯一入口；只有它自己允许直接调用 Icon(...)
        val mbIcon = File(uiRoot, "components/MbIcon.kt")
        assertTrue(mbIcon.isFile, "图标入口 components/MbIcon.kt 不见了")

        // 真的去扫其它界面文件：早先这条只断言 MbIcon.kt 里出现过 imageVector，
        // 那是个恒真的空断言，谁直接写 Icon(...) 都能全绿（2026-12-05 复核发现）
        val offenders = sources().filter { file ->
            file != mbIcon && file.readLines().any { line ->
                val code = line.substringBefore("//")
                code.contains("Icon(") && !code.contains("MbIcon(")
            }
        }

        assertTrue(
            offenders.isEmpty(),
            "图标必须经 components/MbIcon.kt，这些文件直接调了 Icon(...)：$offenders",
        )
    }
}
