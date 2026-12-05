package com.fshake.mapboard.data.map

import android.os.SystemClock
import com.arcgismaps.Color
import com.arcgismaps.geometry.PolylineBuilder
import com.arcgismaps.geometry.SpatialReference
import com.arcgismaps.mapping.symbology.SimpleLineSymbol
import com.arcgismaps.mapping.symbology.SimpleLineSymbolStyle
import com.arcgismaps.mapping.view.Graphic
import com.arcgismaps.mapping.view.GraphicsOverlay
import com.fshake.mapboard.domain.model.GeoPoint
import com.fshake.mapboard.domain.repo.TrackHit
import com.fshake.mapboard.domain.track.RunBoundary
import com.fshake.mapboard.domain.track.TrackMath
import com.fshake.mapboard.domain.track.TrackPalette
import com.fshake.mapboard.domain.track.TrackRunPlan
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * 一条已显示轨迹的渲染层。
 *
 * 为什么一条轨迹一个 [GraphicsOverlay]：Esri 的 `GraphicsOverlay` 是“一组图形的容器”，
 * 分开以后“多条轨迹同时显示、单独关掉一条、只重建某一条”都是 O(1) 的容器操作，
 * 而不是在一张大列表里删删改改。每条轨迹的色级段（[TrackRun]）仍然只属于它自己。
 *
 * 这一层只管“画点与线、找最近的点”，不判断该不该显示、不算统计——那些在仓储与界面里。
 * 所有方法都必须在主线程调用（与 `MapRuntime` 同一个口径）。
 */
internal class TrackLayer(
    val id: String,
    private val scope: CoroutineScope,
    private val spatialReference: SpatialReference,
    /**
     * 所有轨迹共用的那一个叠加层。
     *
     * 为什么不让每条轨迹各占一个 `GraphicsOverlay`：Compose 的 `MapView` 只在首次组合时
     * 消费 `graphicsOverlays` 参数，之后列表变化它不会把新层挂上去——设备实测：导入两条
     * 轨迹后地图上一条线都没有，而缩放（走 proxy）是正常的。共享一个恒定层、各自记住
     * 自己的 Graphic，就能既支持多条、又不依赖“动态挂层”。
     */
    private val overlay: GraphicsOverlay,
) {

    /** 本层加进共享 overlay 的图形；清这一条时只摘自己的，不动别人的。 */
    private val myGraphics = ArrayList<Graphic>()

    private val points = ArrayList<GeoPoint>()
    private val levels = ArrayList<Int>()
    private val breaks = ArrayList<Boolean>()

    /** 已经建好的色级连续段，按时间顺序；一条折线一个 Graphic。 */
    private val runs = ArrayList<TrackRun>()

    /** 当前（最后）一段；段内追加点，换色级时新建一段。 */
    private var currentRun: TrackRun? = null

    /** 色级归并倍数：1 = 原样，[COARSENED_LEVEL_DIVISOR] = 归并成 8 档。 */
    private var levelDivisor: Int = 1

    /**
     * 6 秒兜底重建的定时任务（见 [scheduleRebuild]）。点停下来之后最后几个点会一直留在
     * builder 里不显示，靠它补上。
     */
    private var rebuildJob: Job? = null

    /**
     * 用一整条轨迹重建这一层（历史轨迹、导入的 GPX、停止后定稿都走它）。
     *
     * 返回是否真的画出了东西：只有 1 个点时折线是退化几何、实际什么都不显示。
     */
    fun show(
        newPoints: List<GeoPoint>,
        newLevels: List<Int>,
        segmentStarts: List<Boolean> = emptyList(),
    ): Boolean {
        reset()
        if (newPoints.isEmpty()) {
            return false
        }
        newPoints.forEachIndexed { index, point ->
            points += point
            // 色级缺失按最慢端处理：宁可颜色保守，也不要因为一条缺失的色级整条不画
            levels += newLevels.getOrElse(index) { 0 }
            breaks += segmentStarts.getOrElse(index) { false }
        }
        rebuildRuns()
        coarsenLevelsIfNeeded()
        return runs.any { it.pointCount >= 2 }
    }

    /**
     * 追加一个点，叠加层随之延长（[level] 是它的色级）。
     *
     * 换色级时不是“只给新段加点”，而是让新旧两段**共享边界点**：新点先补进旧段末尾，
     * 新段再以上一个点开头。少这一步，4dp 的线在颜色交界处会留下一个像素级的缺口
     * （斜着走时看得见）。反过来，[newSegment] 为真时两段之间**不能**共享点——那是换了
     * 定位来源，两个坐标之间本来就不该有线。接法统一由 [TrackRunPlan.boundary] 决定。
     */
    fun append(point: GeoPoint, level: Int, newSegment: Boolean = false) {
        points += point
        levels += level
        breaks += newSegment
        val current = currentRun
        val target = effectiveLevel(level)
        when (TrackRunPlan.boundary(target, current?.level, newSegment)) {
            RunBoundary.BREAK -> {
                // 第一个点，或换了来源。上一段可能还有已 add 但没进几何的点（CONTINUE 分支
                // 按 3 点 / 6 秒节流），先把它画出来收尾——否则兜底任务的身份校验已经不成立
                cancelPendingRebuild()
                val now = SystemClock.elapsedRealtime()
                current?.rebuild(now)
                currentRun = startRun(target).also { it.add(point) }
            }

            RunBoundary.SHARE_PREVIOUS -> {
                val now = SystemClock.elapsedRealtime()
                current?.add(point)
                // 段结束了：这一段的形状以后不会再变，强制重建一次，别把缺口留到下一次节流
                cancelPendingRebuild()
                current?.rebuild(now)
                val run = startRun(target)
                points.getOrNull(points.size - 2)?.let(run::add)
                run.add(point)
                run.rebuild(now)
                currentRun = run
                coarsenLevelsIfNeeded()
            }

            RunBoundary.CONTINUE -> {
                val now = SystemClock.elapsedRealtime()
                current?.add(point)
                if (current != null && needsRebuild(current, now)) {
                    cancelPendingRebuild()
                    current.rebuild(now)
                } else {
                    // 点可能就此停下来（记录结束、原地不动），兜底定时把最后几个点画出来
                    current?.let(::scheduleRebuild)
                }
            }
        }
    }

    /**
     * 离 (lat, lon) 最近的**折线段**，返回（较近端点下标, 点到线的距离）。
     *
     * 为什么按线段而不是按顶点算距离：轨迹点间距约 3~6 米，而 10dp 的容差在放大到
     * 1:200 时只有几厘米——点在两颗点之间的线上时，到最近顶点的距离远大于容差，
     * 结果就是“明明点在线上了却不出气泡”（设备实测）。点到线段则只要落在线上就是 0。
     */
    fun nearest(latitude: Double, longitude: Double): Pair<Int, Double>? {
        if (points.isEmpty()) {
            return null
        }
        if (points.size == 1) {
            val only = points[0]
            return 0 to TrackMath.distanceMeters(latitude, longitude, only.latitude, only.longitude)
        }
        var bestIndex = 0
        var best = Double.MAX_VALUE
        for (index in 0 until points.size - 1) {
            // 分段起点之间不能连线（换定位来源），那段“线”在图上本来就不存在
            if (breaks.getOrElse(index + 1) { false }) {
                continue
            }
            val (distance, fraction) = distanceToSegmentMeters(
                latitude,
                longitude,
                points[index],
                points[index + 1],
            )
            if (distance < best) {
                best = distance
                bestIndex = if (fraction < 0.5) index else index + 1
            }
        }
        return bestIndex to best
    }

    /**
     * 缩放要用的点集：只取“点最多的那一段”。
     *
     * 跨来源的假点（模拟器上 fused 报的那两颗加州点）会把包围盒撑到整个地球，
     * 打开一条轨迹时地图一张开就是世界地图。
     */
    fun fitPoints(): List<GeoPoint> {
        if (points.isEmpty()) {
            return emptyList()
        }
        val fitRange = TrackRunPlan.segments(breaks).maxByOrNull { it.last - it.first + 1 }
        return if (fitRange != null && fitRange.last > fitRange.first) {
            points.subList(fitRange.first, fitRange.last + 1)
        } else {
            points
        }
    }

    /**
     * 第 [index] 个点的命中结果（气泡用）；索引越界返回 null。
     *
     * 只回索引与坐标：气泡要显示的统计由仓储现查，地图侧不负责算累计距离。
     */
    fun hitAt(index: Int): TrackHit? {
        val point = points.getOrNull(index) ?: return null
        return TrackHit(
            trackId = id,
            pointIndex = index,
            latitude = point.latitude,
            longitude = point.longitude,
        )
    }

    fun clear() {
        reset()
    }

    // ---- 内部 ----

    /** 清空图形与全部内部状态（保留 overlay 本身：容器还在，只是没有图形）。 */
    private fun reset() {
        cancelPendingRebuild()
        if (myGraphics.isNotEmpty()) {
            overlay.graphics.removeAll(myGraphics)
            myGraphics.clear()
        }
        runs.clear()
        currentRun = null
        points.clear()
        levels.clear()
        breaks.clear()
        levelDivisor = 1
    }

    /**
     * 兜底重建：6 秒内没有新点也要把最后几个点画出来。
     *
     * 任务用 [currentRun] 的身份做校验：换段/清空之后旧任务自然什么都不做。
     */
    private fun scheduleRebuild(run: TrackRun) {
        cancelPendingRebuild()
        rebuildJob = scope.launch {
            delay(TRACK_REDRAW_MILLIS)
            if (run === currentRun && run.pendingPoints > 0) {
                run.rebuild(SystemClock.elapsedRealtime())
            }
        }
    }

    private fun cancelPendingRebuild() {
        rebuildJob?.cancel()
        rebuildJob = null
    }

    /**
     * 按当前 points/levels 整条重新分段。
     *
     * 只在两处调用：一次性显示（[show]）与色级归并。记录中的逐点延长走 [append]，
     * 不经过这里——重放 8 小时的点只为加一个点是不可接受的。
     */
    private fun rebuildRuns() {
        cancelPendingRebuild()
        if (myGraphics.isNotEmpty()) {
            overlay.graphics.removeAll(myGraphics)
            myGraphics.clear()
        }
        runs.clear()
        currentRun = null
        var current: TrackRun? = null
        var previous: GeoPoint? = null
        for (index in points.indices) {
            val point = points[index]
            val level = effectiveLevel(levels[index])
            val run = current
            val boundary = TrackRunPlan.boundary(level, run?.level, breaks.getOrElse(index) { false })
            when (boundary) {
                RunBoundary.BREAK -> current = startRun(level).also { it.add(point) }

                RunBoundary.SHARE_PREVIOUS -> {
                    // 旧段补到边界点，新段从上一个点起——两段共享这一个点
                    run?.add(point)
                    current = startRun(level).also { next ->
                        previous?.let(next::add)
                        next.add(point)
                    }
                }

                RunBoundary.CONTINUE -> run?.add(point)
            }
            previous = point
        }
        val now = SystemClock.elapsedRealtime()
        runs.forEach { it.rebuild(now) }
        currentRun = current
    }

    /** 开一段：一条折线、一个 Graphic、一种颜色。 */
    private fun startRun(level: Int): TrackRun {
        val builder = PolylineBuilder(spatialReference)
        val symbol = SimpleLineSymbol(
            SimpleLineSymbolStyle.Solid,
            Color(TrackPalette.colorAt((level + 0.5) / COLOR_LEVELS)),
            TRACK_LINE_WIDTH,
        )
        // 初始几何是空折线：第一段只有一个点时先不画，等第二个点进来再给形状
        val graphic = Graphic(builder.toGeometry(), symbol)
        val run = TrackRun(level, graphic, builder)
        runs += run
        overlay.graphics.add(graphic)
        myGraphics += graphic
        return run
    }

    /**
     * 段数超过上限时按 `level / 4` 归并成 8 档重画。
     *
     * 极端抖动（速度在某一级边界来回跳）会让段数失控，而一段就是一个 Graphic：上万条
     * 折线时渲染与几何重建都会卡。只归并一次，8 档已经是“还看得出快慢”的下限。
     */
    private fun coarsenLevelsIfNeeded() {
        if (runs.size <= MAX_TRACK_RUNS || levelDivisor > 1) {
            return
        }
        levelDivisor = COARSENED_LEVEL_DIVISOR
        Timber.w(
            "轨迹色级段数过多（%d，轨迹 %s），按 level/%d 归并成 8 档重画",
            runs.size,
            id,
            COARSENED_LEVEL_DIVISOR,
        )
        rebuildRuns()
    }

    /** 几何重建节流：每 [TRACK_REDRAW_POINTS] 个点或每 [TRACK_REDRAW_MILLIS] 毫秒一次。 */
    private fun needsRebuild(run: TrackRun, nowMillis: Long): Boolean =
        run.pendingPoints >= TRACK_REDRAW_POINTS ||
            nowMillis - run.lastRebuildAtMillis >= TRACK_REDRAW_MILLIS

    /** 归并后的色级；[levelDivisor] 为 1 时原样返回。 */
    private fun effectiveLevel(level: Int): Int =
        if (levelDivisor <= 1) level else level / levelDivisor

    /** 点到一条线段的距离（米）与投影比例 [0,1]；`xy` 在局部平面上的换算是线性的。 */
    private fun distanceToSegmentMeters(
        latitude: Double,
        longitude: Double,
        a: GeoPoint,
        b: GeoPoint,
    ): Pair<Double, Double> {
        val metersPerDegree = 111_194.93
        val scaleX = metersPerDegree * kotlin.math.cos(Math.toRadians(latitude))
        val bx = (b.longitude - a.longitude) * scaleX
        val by = (b.latitude - a.latitude) * metersPerDegree
        val px = (longitude - a.longitude) * scaleX
        val py = (latitude - a.latitude) * metersPerDegree
        val lengthSquared = bx * bx + by * by
        if (lengthSquared <= 0.0) {
            return TrackMath.distanceMeters(latitude, longitude, a.latitude, a.longitude) to 0.0
        }
        val fraction = ((px * bx + py * by) / lengthSquared).coerceIn(0.0, 1.0)
        val closestLat = a.latitude + (b.latitude - a.latitude) * fraction
        val closestLon = a.longitude + (b.longitude - a.longitude) * fraction
        return TrackMath.distanceMeters(latitude, longitude, closestLat, closestLon) to fraction
    }

    private companion object {
        /** 速度色级数，与 `TrackColorScale` 的 32 级一致：色级 → 色带位置的换算用它。 */
        const val COLOR_LEVELS = 32.0

        /** 折线线宽（dp），与现版 GPX 轨迹一致。 */
        const val TRACK_LINE_WIDTH = 4f

        /**
         * 几何重建节流：每 3 个点或每 6 秒重建一次折线。
         *
         * 2 秒一个点时，不节流就是每点重建一条上万点的折线；节流后最多落后 2 个点
         * （约 4 秒），静止时 6 秒内必然补上，视觉上仍是连续的。
         */
        const val TRACK_REDRAW_POINTS = 3
        const val TRACK_REDRAW_MILLIS = 6_000L

        /** 色级段数上限：超过就归并成 8 档（一段一个 Graphic，不能让它失控）。 */
        const val MAX_TRACK_RUNS = 512

        /** 归并倍数：32 级 / 4 = 8 档。 */
        const val COARSENED_LEVEL_DIVISOR = 4
    }
}

/**
 * 一条“色级连续段”：相邻且色级相同的点共用一条折线、一个 [Graphic]。
 *
 * Esri 的几何不可变，改线只能整条重建，所以这里同时持有 builder（累积点）与 graphic
 * （给渲染用）；重建频率由 [TrackLayer] 的节流决定，[TrackRun] 自己只记账。
 */
private class TrackRun(
    val level: Int,
    val graphic: Graphic,
    private val builder: PolylineBuilder,
) {

    /** 已写进 builder 的点数；少于 2 点时折线是退化几何，先不画。 */
    var pointCount: Int = 0
        private set

    /** 距上一次重建新增的点数。 */
    var pendingPoints: Int = 0
        private set

    /** 上一次重建的时刻（[SystemClock.elapsedRealtime]）。 */
    var lastRebuildAtMillis: Long = 0L
        private set

    /** 追加一个点。坐标顺序是（经度, 纬度），与 WGS84 builder 的 x/y 对应。 */
    fun add(point: GeoPoint) {
        builder.addPoint(point.longitude, point.latitude)
        pointCount++
        pendingPoints++
    }

    /** 把当前 builder 的形状整体换给 graphic；单点先跳过（退化几何不画）。 */
    fun rebuild(nowMillis: Long) {
        if (pointCount < 2) {
            return
        }
        graphic.geometry = builder.toGeometry()
        pendingPoints = 0
        lastRebuildAtMillis = nowMillis
    }
}
