package com.fshake.mapboard.domain.track

/**
 * 轨迹叠加层的“折线分段”规则：每个点与上一点之间该怎么接。
 *
 * 为什么要分段：Esri 的线符号是单色的，一条折线只能一个颜色，所以色级一变就得另起一条；
 * 而**换定位来源**的地方连一条线都不该有——两个来源的坐标可能差几公里，连起来就是一条
 * 凭空多出来的假线（设备实测：fused 报加州、gps 在杭州，画出了一条跨太平洋的直线）。
 *
 * 为什么单独抽出来：真正的实现在 `:data` 的 `MapRuntime` 里，它直接操作 ArcGIS 对象，
 * 只能上设备跑。把“该不该断”这个判断留在这里，就能在 JVM 单测里钉住行为。
 */
enum class RunBoundary {
    /** 同色级、同一分段：接到当前折线末尾。 */
    CONTINUE,

    /** 色级变了：当前折线补上这个点收尾，新折线再以这个点开头——两段共享边界点，不留缝隙。 */
    SHARE_PREVIOUS,

    /** 分段起点（换了定位来源），或是整条线的第一个点：不连线，从这个点另起一条折线。 */
    BREAK,
}

object TrackRunPlan {

    /**
     * [level] 这个点相对于当前折线该用什么接法。
     *
     * [runLevel] 是当前折线的色级，`null` 表示还没有任何折线（第一个点）。
     * [segmentStart] 是 `TrackPoint.startsSegment`：这个点开启了新分段。
     *
     * 分段起点优先于色级：哪怕色级碰巧相同也要断开，否则两个来源之间仍会连出一条直线。
     */
    fun boundary(level: Int, runLevel: Int?, segmentStart: Boolean): RunBoundary = when {
        runLevel == null -> RunBoundary.BREAK
        segmentStart -> RunBoundary.BREAK
        runLevel != level -> RunBoundary.SHARE_PREVIOUS
        else -> RunBoundary.CONTINUE
    }

    /**
     * 按分段起点把点切成若干段，返回每段的索引区间（首尾相接、覆盖全部点）。
     *
     * 用途是“打开一条轨迹时缩放到哪儿”：整条轨迹的包围盒会被跨来源的假点撑到整个地球，
     * 于是地图一张开就是世界地图、什么也看不见。取点最多的一段来缩放，既不依赖假点，
     * 也不会因为一次换来源就把整条轨迹裁掉一半。
     */
    fun segments(segmentStarts: List<Boolean>): List<IntRange> {
        if (segmentStarts.isEmpty()) return emptyList()
        val result = ArrayList<IntRange>()
        var start = 0
        for (index in 1 until segmentStarts.size) {
            if (segmentStarts[index]) {
                result += start..(index - 1)
                start = index
            }
        }
        result += start..(segmentStarts.size - 1)
        return result
    }
}
