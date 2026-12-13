package com.fshake.mapboard.data.map

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 蓝点优选器的接线守卫：注入器 provider 名要传到 `BestFixFilter`，重启时要把上一次的判断续上。
 *
 * 为什么值得守：`BestFixFilter` 的规则由 domain 单测覆盖，但**接线**单测看不见——
 * ① 模拟器上 `gps`/`fused` 一直报同一个固定的错误坐标且每秒回调，漏传优先名单，蓝点就跟着那两条走；
 * ② `CustomLocationDataSource` 每次 start 都新建 `LocationProvider`，新优选器从零开始时会把
 * `replay = 1` 重放的上一颗原始采样无条件放行，蓝点在亮屏后先跳到被压制的来源、再跳回来。
 *
 * 守源码而不是行为，与 `LocationRefreshSourceGuardTest`、`OverlayOwnershipGuardTest` 同一条先例：
 * 逻辑在 Esri 显示层，JVM 单测拿不到 `LocationDisplay`。
 */
class BlueDotSourceGuardTest {

    private val repository = SourceGuardSupport.source(
        "data/src/main/kotlin/com/fshake/mapboard/data/map/MapRepositoryImpl.kt",
    )
    private val trackRepository = SourceGuardSupport.source(
        "data/src/main/kotlin/com/fshake/mapboard/data/track/TrackRepositoryImpl.kt",
    )

    /** 取从 [start] 到 [end] 之间的源码；两个标记缺一个就判失败，不退化到文件末尾。 */
    private fun slice(text: String, start: String, end: String): String {
        val from = text.indexOf(start)
        assertTrue(from >= 0, "找不到 $start：函数或变量改名的话这条守卫要跟着改")
        val to = text.indexOf(end, from)
        assertTrue(to > from, "找不到 $end（$start 之后）：取文本边界失效，守卫会静默放宽")
        return text.substring(from, to)
    }

    @Test
    fun bridgePassesDebugProviderToBestFixFilter() {
        val text = repository.readText(Charsets.UTF_8)
        // 只取构造那一句（`selectStableFixes` 之后没有别的顶层 fun，functionBody 会取到文件末尾）
        val construction = slice(text, "val pick = BestFixFilter(", "return filter")
        assertTrue(
            construction.contains("preferredProviders"),
            "蓝点优选器没有传来源偏好：模拟器上注入的轨迹会被 gps/fused 的固定坐标挤掉",
        )
        assertTrue(
            construction.contains("TrackDebugProvider.SIMULATED"),
            "蓝点与记录必须用同一个注入器常量，各自写字面量迟早会对不上",
        )
    }

    @Test
    fun bridgeSeedsNewFilterWithLastAcceptedFix() {
        val text = repository.readText(Charsets.UTF_8)
        // 每个 display start 都是新的 LocationProvider：新优选器必须先吃上一颗已接受的采样，
        // 接受时再把新的记下来（两件事在同一段代码里，一起守）
        val body = slice(text, "lastAcceptedFix?.let", "val dataSource")
        assertTrue(
            body.contains("pick.accept("),
            "新优选器没有续上一次的判断：重放的旧点（可能来自被压制的来源）会把蓝点拽跑",
        )
        assertTrue(
            body.contains("lastAcceptedFix = sample"),
            "被接受的采样没有记下来：下一次重启就没有东西可续",
        )
    }

    @Test
    fun recordingUsesTheSameProviderName() {
        val text = trackRepository.readText(Charsets.UTF_8)
        val body = slice(text, "val filter = TrackPointFilter(", "var nextSeq")
        assertTrue(
            body.contains("TrackDebugProvider.SIMULATED"),
            "记录侧的来源偏好也是这个常量：改名只该改一处，两边必须同源",
        )
    }
}
