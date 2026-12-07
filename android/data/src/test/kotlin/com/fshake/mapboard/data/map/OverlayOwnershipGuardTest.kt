package com.fshake.mapboard.data.map

import java.io.File
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 叠加层所有权的源码守卫。
 *
 * 2026-12-07 07:58 的崩溃（`ObjectAlreadyOwnedException`，栈顶 `MutableListImpl.add` →
 * `CoreVector.nativeAdd`）根因是 `GraphicsOverlay` 被做成了进程级常量：新 `MapView` 挂层时，
 * 上一套层还归旧视图所有。修法有三条，缺一条就复发：
 *
 * 1. **每来一个新视图就取一套新的**（`MapRuntime.takeOverlays`），不能把同一套交给两个视图；
 * 2. 取新的同时必须**按缓存数据把已有图形重画到新层上**（`TrackLayer.rebind` / `redrawMeasure`），
 *    图形属于旧层，搬不过来；
 * 3. 界面必须在 `MapSurface`（也就是 `MapView`）**组合之前**取。
 *
 * 为什么扫源码而不是跑行为：Esri 对象要真机或模拟器才能构造，JVM 单测里造不出来；而这三条
 * 又都是“删一行就复发”的形态，靠人盯必漏。
 */
class OverlayOwnershipGuardTest {

    private val runtime: File = source("data/src/main/kotlin/com/fshake/mapboard/data/map/MapRuntime.kt")
    private val trackLayer: File = source("data/src/main/kotlin/com/fshake/mapboard/data/map/TrackLayer.kt")
    private val mapScreen: File = source("app/src/main/kotlin/com/fshake/mapboard/ui/map/MapScreen.kt")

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

    /** 顶层函数的起点：允许 `suspend` / `private` / `internal` 前缀。 */
    private val topLevelFun = Regex("(?m)^    (?:suspend )?(?:private |internal )?fun ")

    /**
     * 取某个顶层函数的源码：从签名到下一个顶层 `fun` 为止。
     *
     * 边界不能只找 `\n    fun `——`showTrack`、`appendTrackPoint` 前面是 `suspend fun`，
     * 漏掉它们就会把两个函数算进前一个函数的“函数体”，断言随之失真。
     */
    private fun functionBody(text: String, signature: String): String {
        val start = text.indexOf("fun $signature")
        assertTrue(start >= 0, "找不到函数 $signature：函数改名的话这条守卫要跟着改")
        val end = topLevelFun.find(text, start + 1)?.range?.first ?: text.length
        return text.substring(start, end)
    }

    @Test
    fun everyNewViewTakesAFreshOverlaySet() {
        val body = functionBody(runtime.readText(Charsets.UTF_8), "takeOverlays(")

        assertTrue(
            body.contains("rotateOverlays("),
            "取叠加层时没有整组换代：第二套视图会拿到仍归旧视图所有的层，addAll 照样抛所有权异常",
        )
    }

    @Test
    fun rotatingOverlaysRedrawsExistingGraphics() {
        val runtimeText = runtime.readText(Charsets.UTF_8)
        val rotate = functionBody(runtimeText, "rotateOverlays(")

        assertTrue(
            rotate.contains("rebind("),
            "换代后没有让轨迹层重画到新层上：图形属于旧层，不重画等于把已显示的轨迹全丢了",
        )
        assertTrue(
            rotate.contains("redrawMeasure("),
            "换代后没有重画量算图形：量算中的点和线会从新视图上消失，而界面仍显示着数",
        )

        val rebind = functionBody(trackLayer.readText(Charsets.UTF_8), "rebind(")
        assertTrue(
            rebind.contains("rebuildRuns("),
            "rebind 只换了层引用、没有按缓存点重建图形：轨迹在新视图上会一条都不显示",
        )
    }

    @Test
    fun overlaysAreNotProcessLevelConstants() {
        val text = runtime.readText(Charsets.UTF_8)

        assertTrue(
            !Regex("""private\s+val\s+trackOverlay\b""").containsMatchIn(text),
            "叠加层不能退回进程级常量：它与 ArcGISMap 一样，一个对象同一时刻只能挂在一个 MapView 上",
        )
        assertTrue(
            Regex("""private\s+var\s+overlays\s*=\s*OverlaySet\(\)""").containsMatchIn(text),
            "叠加层必须是一套可整组替换的 var（OverlaySet），每次新视图来取时换代",
        )
    }

    @Test
    fun trackLayerOverlaysAreSwappable() {
        val text = trackLayer.readText(Charsets.UTF_8)

        assertTrue(
            Regex("""private\s+var\s+overlay\s*:\s*GraphicsOverlay""").containsMatchIn(text),
            "TrackLayer 的层必须是 var：换层靠 rebind 改引用，写成 val 就只能重建整个 TrackLayer",
        )
        assertTrue(
            Regex("""fun\s+rebind\(""").containsMatchIn(text),
            "TrackLayer 必须提供 rebind：按缓存点在新层上重建图形",
        )
    }

    @Test
    fun mapScreenTakesOverlaysBeforeTheMapViewIsComposed() {
        val text = mapScreen.readText(Charsets.UTF_8)
        val taken = text.indexOf("viewModel.takeOverlays()")
        val composed = text.indexOf("MapSurface(")

        assertTrue(taken >= 0, "地图页没有再向运行时取叠加层：新视图会拿到别处用着的那一套")
        assertTrue(composed >= 0, "地图页找不到 MapSurface( 调用：组合入口改名的话这条守卫要跟着改")
        assertTrue(
            taken < composed,
            "取叠加层必须发生在 MapSurface 组合之前：反了的话 MapView 先挂上的还是上一套层",
        )
        assertTrue(
            text.contains("graphicsOverlays = overlays"),
            "取到的那一套必须真的交给 MapSurface，否则取了个摆设、MapView 挂的还是别的层",
        )
    }
}
