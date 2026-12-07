package com.fshake.mapboard.ui

import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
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

    /**
     * 属性表翻页栏不许再用 `weight` 抢宽度。
     *
     * 2026-12-06 用户报“部分设备上左下角文字挤成一坨”：窄屏 + 系统大字号时，
     * 一行里四个按钮把宽度吃光，`weight(1f)` 那一格被压到 0，「共 N 条」就糊成一条竖线。
     * 修法是改成两行，所以这条守卫盯的就是“别再回到单行 + weight”的老形态。
     */
    @Test
    fun attributeTablePagerDoesNotSqueezeItsText() {
        val file = File(uiRoot, "attribute/AttributeTableScreen.kt")
        assertTrue(file.isFile, "属性表面板不见了：$file")
        val text = file.readText()
        val start = text.indexOf("private fun Pager(")
        assertTrue(start >= 0, "找不到 Pager：函数被改名的话这条守卫要跟着改")
        // 取到下一个顶层声明为止（Pager 是文件里最后一个函数，后面只剩常量）
        val pager = text.substring(start).substringBefore("private const val COLUMN_WIDTH_DP")

        assertTrue(
            !pager.contains("weight("),
            "翻页栏里出现 weight( 了：单行布局在大字号窄屏上会把文字压成一坨",
        )
    }

    /**
     * 轨迹点气泡不许再“跟着地图走”（用户 2026-12-06 裁决：跟着走看着卡）。
     *
     * 修完那版本来是按视点重算屏幕坐标的（`trackPointScreenPosition`），用户明确要求改回
     * 固定位置 + 可拖动。这条守卫盯的就是“别再回到重算位置的老形态”。
     */
    @Test
    fun trackPointCalloutKeepsAStablePosition() {
        val file = File(uiRoot, "map/MapScreen.kt")
        assertTrue(file.isFile, "地图页不见了：$file")
        val text = file.readText()

        assertTrue(
            !text.contains("trackPointScreenPosition") && !text.contains("screenPositionOf"),
            "气泡又按视点重算屏幕位置了：用户要求固定位置 + 拖动，跟随会看着卡",
        )
        assertTrue(
            text.contains("detectDragGestures"),
            "气泡必须可拖动：没有任何拖动手势，用户只能接受它挡在默认位置",
        )
    }

    /**
     * 记录用时与“有没有定位到”无关（用户 2026-12-06 要求）。
     *
     * 早先实现里计时 composable 收一个 `hasPoint`，一颗点都没落时返回 null，
     * 于是刚点「开始记录」的那几秒显示 `--:--`，看着像没启动。
     *
     * 2026-12-07 复核：真正的实现已经换到 `rememberRecordingClock`（它同时给出“此刻”，
     * 供“定位已 N 秒未更新”复用），守卫必须跟着换——只盯旧名字的话，加回 `hasPoint`
     * 也照样绿。
     */
    @Test
    fun recordingClockIgnoresWhetherAnyPointArrived() {
        val file = File(uiRoot, "track/RecordClock.kt")
        assertTrue(file.isFile, "记录时钟不见了：$file")
        val text = file.readText()
        val signature = text.substringAfter("fun rememberRecordingClock(")
            .substringBefore("): RecordingClock?")

        assertTrue(
            !signature.contains("hasPoint") && !text.contains("pointCount"),
            "记录计时又去看有没有点了：用户要求点下开始就一秒一秒走",
        )
    }

    /**
     * 设置页固定三段：地图 / 轨迹记录 / 关于（用户 2026-12-06 指出“关于”被并进轨迹组）。
     *
     * 只查常量名字出现是不够的——标题写在注释里、或写在一个不再渲染的分支里照样能过。
     * 这里要求三次**渲染调用**按顺序出现。
     */
    @Test
    fun settingsKeepThreeLabelledSections() {
        val file = File(uiRoot, "settings/SettingsScreen.kt")
        assertTrue(file.isFile, "设置页不见了：$file")
        val text = file.readText()

        val renders = listOf("settings_map_section", "settings_track_section", "settings_about_section")
            .map { id -> "stringResource(R.string.$id)" to text.indexOf("stringResource(R.string.$id)") }
        renders.forEach { (call, index) ->
            assertTrue(index >= 0, "设置页缺少组标题渲染调用 $call：三段必须各有标题")
        }
        val order = renders.map { it.second }
        assertEquals(order.sorted(), order, "三段标题必须按 地图 → 轨迹记录 → 关于 的顺序渲染")
        assertEquals(
            renders.size,
            Regex("stringResource\\(R\\.string\\.settings_(map|track|about)_section\\)")
                .findAll(text).count(),
            "组标题渲染调用数必须正好三个",
        )
    }

    /**
     * 速度曲线的颜色必须来自共享色带（A8）。
     *
     * 图表与地图线同色是这个功能的卖点；一旦有人图省事在图表里写死一组蓝黄红，
     * 两边就对不上，而截图上很难一眼看出来。所以盯两件事：必须引用 `TrackPalette`，
     * 且不许出现写死的颜色字面量。
     */
    @Test
    fun chartColorsComeFromTheSharedPalette() {
        val file = File(uiRoot, "track/TrackChart.kt")
        assertTrue(file.isFile, "图表组件不见了：$file")
        val text = file.readText()

        assertTrue(text.contains("TrackPalette.colorAt"), "图表没用共享色带，颜色会和地图线不一致")
        assertTrue(
            !Regex("Color\\(0x[0-9A-Fa-f]{8}\\)").containsMatchIn(text),
            "图表里出现了写死的颜色字面量：颜色只能取主题或 TrackPalette",
        )
    }

    /**
     * 图表的几何换算必须是纯函数（A8）。
     *
     * `ChartMath` 全是“值→像素”的算术，靠单测钉住；它一旦 import android.*，就不能在纯 JVM
     * 单测里跑，那批断言会一起失效。
     */
    @Test
    fun chartMathStaysPure() {
        val file = File(uiRoot, "track/ChartMath.kt")
        assertTrue(file.isFile, "图表几何不见了：$file")
        val text = file.readText()

        assertTrue(
            !text.lines().any { it.startsWith("import android.") },
            "ChartMath 不许依赖 android.*：它是纯算术，要留在 JVM 单测里",
        )
    }
}
