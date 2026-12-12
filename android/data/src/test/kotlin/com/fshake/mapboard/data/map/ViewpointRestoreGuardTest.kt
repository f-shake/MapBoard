package com.fshake.mapboard.data.map

import java.io.File
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 视点恢复的源码守卫。
 *
 * 2026-12-12 的缺陷：记录轨迹期间回到地图页，地图闪一下重新加载后停在全世界。根因是
 * `MapView` 换代之后没人给新视图恢复视点，而恢复旧写法走“当前代理”（新旧视图交叠时会
 * 落到正在销毁的旧视图上），新视图于是停在默认的世界范围，退出时还把世界范围写回
 * `layers.json`。
 *
 * 修法有三条，缺一条就复发：
 * 1. **恢复只在 `attachProxy` 发生**（那时代理就是新视图）；
 * 2. **`rebuildMap` 不许自己恢复**（那里的代理可能还是旧视图）；
 * 3. **范围回调与保存值都经过 `ViewpointMemory`**（否则新视图的默认世界范围照样能顶掉老位置）。
 *
 * 为什么扫源码而不跑行为：Esri 对象要真机或模拟器才能构造，JVM 单测里造不出来；而这三条
 * 都是“删一行就复发”的形态，靠人盯必漏。
 */
class ViewpointRestoreGuardTest {

    private val runtime: File = source("data/src/main/kotlin/com/fshake/mapboard/data/map/MapRuntime.kt")
    private val mapViewModel: File =
        source("app/src/main/kotlin/com/fshake/mapboard/ui/map/MapViewModel.kt")

    private fun source(relativePath: String): File = SourceGuardSupport.source(relativePath)

    private fun functionBody(text: String, signature: String): String =
        SourceGuardSupport.functionBody(text, signature)

    @Test
    fun `every restore path uses zero padding`() {
        val text = runtime.readText(Charsets.UTF_8)

        // 两条恢复路径都必须零内边距：输入本身就是可见范围，再留白会让比例尺一次比一次小
        for (signature in listOf("attachProxy(", "restoreSavedViewpoint(")) {
            assertTrue(
                functionBody(text, signature).contains("RESTORE_PADDING"),
                "$signature 没有用零内边距：恢复的输入是可见范围，留白会让比例尺一次比一次小",
            )
        }
        assertTrue(
            !functionBody(text, "restoreSavedViewpoint(").contains("DEFAULT_PADDING"),
            "视点回位用回了默认内边距：删图层或导出回位会把比例尺压小",
        )
    }

    @Test
    fun `a new view is the only place that restores the viewpoint`() {
        val body = functionBody(runtime.readText(Charsets.UTF_8), "attachProxy(")

        assertTrue(
            body.contains("onViewAttached("),
            "新视图挂上时没有向视点记忆要恢复目标：新视图会停在默认的世界范围",
        )
        assertTrue(
            body.contains("applyViewpoint("),
            "取了恢复目标却没有真正发给新视图：地图照样停在全世界",
        )
        assertTrue(
            body.contains("onRestoreFailed("),
            "恢复失败没有通知视点记忆：失败之后世界范围会被当成可信位置写进保存值",
        )
        assertTrue(
            body.contains("RESTORE_PADDING"),
            "恢复带了内边距：恢复的输入本身就是可见范围，再留白会让比例尺一次比一次小，几次旋屏后接近世界范围",
        )
        assertTrue(
            body.contains("epoch != viewEpoch"),
            "恢复回执没有校验视图编号：迟到的失败会清掉新视图的恢复态，让世界范围落进保存值",
        )
    }

    @Test
    fun `map rebuild does not restore through the current proxy`() {
        val text = runtime.readText(Charsets.UTF_8)
        val body = functionBody(text, "rebuildMap(")

        assertTrue(
            !body.contains("zoomToViewpoint(") && !body.contains("applyViewpoint(") &&
                !body.contains("restoreSavedViewpoint("),
            "rebuildMap 又在恢复视点了：此刻的代理可能还是即将销毁的旧视图，恢复会打在旧图上",
        )
        assertTrue(
            body.contains("rebindSessionAfterRebuild("),
            "rebuildMap 的骨架变了：这条守卫要跟着改",
        )

        // rebuildMap 的退路 hardRebuild 也在同一个协程里跑：把恢复塞进那里同样打到旧视图
        val hardRebuild = functionBody(text, "hardRebuild(")
        assertTrue(
            !hardRebuild.contains("zoomToViewpoint(") && !hardRebuild.contains("applyViewpoint(") &&
                !hardRebuild.contains("restoreSavedViewpoint("),
            "hardRebuild 里也在恢复视点：它是 rebuildMap 的退路，代理同样可能是旧视图",
        )
    }

    @Test
    fun `viewport callbacks go through the memory`() {
        val body = functionBody(runtime.readText(Charsets.UTF_8), "updateViewpoint(")

        assertTrue(
            body.contains("onExtentChanged("),
            "范围回调没有经过视点记忆：新视图第一帧的世界范围会直接覆盖保存值",
        )
        assertTrue(
            !body.contains("lastViewpoint"),
            "范围回调又直接写字段了：绕过了“世界范围不覆盖老位置”的甄别",
        )
    }

    @Test
    fun `current viewpoint reads the memory`() {
        val body = functionBody(runtime.readText(Charsets.UTF_8), "currentViewpoint(")

        assertTrue(
            body.contains("viewpoints.current"),
            "currentViewpoint 没有读视点记忆：界面保存的会是别处的值",
        )
    }

    @Test
    fun `detached view ends the restore state`() {
        val body = functionBody(runtime.readText(Charsets.UTF_8), "detachView(")

        assertTrue(
            body.contains("onViewDetached("),
            "视图销毁没有通知视点记忆：恢复态会挂在一个已经不存在的视图上",
        )
    }

    @Test
    fun `restored viewpoints are projected before use`() {
        val text = runtime.readText(Charsets.UTF_8)
        val apply = functionBody(text, "applyViewpoint(")

        assertTrue(
            apply.contains("projectedEnvelope("),
            "恢复没有按坐标系投影：WGS84 度会被当成米，落到零经度零纬度附近",
        )

        val projected = functionBody(text, "projectedEnvelope(")
        assertTrue(
            projected.contains("SpatialReference.wgs84()"),
            "WGS84 视点没有按度建包络，投影就无从谈起",
        )
        assertTrue(
            projected.contains("Crs.UNKNOWN"),
            "认不出的坐标系必须跳过，不能猜成 Web Mercator",
        )
    }

    @Test
    fun `locate refuses the origin fallback`() {
        val body = functionBody(runtime.readText(Charsets.UTF_8), "centerOnLocation(")

        assertTrue(
            body.contains("isUsableFix("),
            "定位按钮没有校验定位点：未出点时的 (0,0) 会把地图挪到零经度零纬度，而且不给提示",
        )
    }

    @Test
    fun `unsavable viewpoints are filtered before restore and save`() {
        val text = mapViewModel.readText(Charsets.UTF_8)

        assertTrue(
            functionBody(text, "applyProject(").contains("ViewpointRules.isProjectable"),
            "工程视点没有可用性校验：退化视点会让地图停在零经度零纬度",
        )
        assertTrue(
            functionBody(text, "saveState(").contains("ViewpointRules.isProjectable"),
            "保存视点没有可用性校验：退化值会被固化进 layers.json",
        )
        assertTrue(
            functionBody(text, "saveState(").contains("SetSelectedIndex"),
            "保存选中项被视点可用性连带跳过了：全仓只有这一处写 SetSelectedIndex",
        )
    }

    @Test
    fun `the old plain viewpoint field is gone`() {
        val text = runtime.readText(Charsets.UTF_8)

        assertTrue(
            !text.contains("lastViewpoint"),
            "又出现了裸的 lastViewpoint 字段：恢复与保存的值会绕过视点记忆，缺陷会复发",
        )
    }
}
