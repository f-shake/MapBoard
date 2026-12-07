package com.fshake.mapboard.data.map

import android.os.SystemClock
import com.arcgismaps.Color
import com.arcgismaps.geometry.Point
import com.arcgismaps.geometry.PolylineBuilder
import com.arcgismaps.geometry.SpatialReference
import com.arcgismaps.mapping.symbology.SimpleLineSymbol
import com.arcgismaps.mapping.symbology.SimpleLineSymbolStyle
import com.arcgismaps.mapping.symbology.SimpleMarkerSymbol
import com.arcgismaps.mapping.symbology.SimpleMarkerSymbolStyle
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
 * 图形画的是一层**所有轨迹共用**的叠加层（`MapRuntime.OverlaySet.track`），不是一条轨迹一层：
 * 多条轨迹各占一层就要在组合之后动态往 `MapView` 上挂层，而层列表一变就得整表比对重挂。
 * 共享一层之后，“多条轨迹同时显示、单独关掉一条、只重建某一条”仍然只动容器里的图形
 * （各层自己记住自己的 `Graphic`），每条轨迹的色级段（[TrackRun]）也只属于它自己。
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
     * 为什么不让每条轨迹各占一个 `GraphicsOverlay`：多条轨迹各占一层，多一条就要在组合之后
     * 往 `MapView` 上挂一层（层列表一变就得整表比对再重挂）。共享一个恒定层、各自记住自己
     * 的 Graphic，既支持多条，又不动 `MapView` 的层列表。
     *
     * 层本身在视图重建时会整组换代（`MapRuntime.rotateOverlays`），所以这里是 `var`：
     * 通过 [rebind] 换到新层上重画。`GraphicsOverlay` 只能挂在一个 `MapView` 上，旧层跟着
     * 旧视图一起作废。
     */
    private var overlay: GraphicsOverlay,
    /**
     * 选中点标志专用的叠加层（在 [overlay] 之上）。
     *
     * 为什么单开一层：`GraphicsOverlay` 内部是按**添加顺序**画的，而轨迹的线段在
     * “重建色级段”与“兜底重建”时会被重新加进去——加在标志之后，线就压在圆环上面。
     * 真机实测（2026-12-06 16:49 截图放大 8 倍）：红线直接从白心上穿过去，看着像“点掉到了线下面”。
     * 分层之后无论线段重画多少次，标志始终在最上面。
     */
    private var markerOverlay: GraphicsOverlay,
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

    /** 被点中的点下标（-1 = 没有标志）；重建图形后要按它把标志补回来。 */
    private var markerIndex: Int = -1

    /** 选中点标志的图形；它不在 [runs] 里，单独持有便于随时撤掉。 */
    private var markerGraphic: Graphic? = null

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
     * 换到新的一套叠加层上重画（视图重建时整组换代，见 `MapRuntime.rotateOverlays`）。
     *
     * 旧层里的图形搬不过来（`Graphic` 属于它所在的那一层），只能按缓存下来的点重建；
     * 缓存本身（点、色级、断段）原样保留，所以调用方不需要重新 [show] 一遍。
     *
     * [markerIndex] 也保留：重建末尾 [rebuildRuns] 会按它把圆环标志补在新标志层上。
     */
    fun rebind(track: GraphicsOverlay, marker: GraphicsOverlay) {
        overlay = track
        markerOverlay = marker
        // 旧图形属于旧层，不能再引用：留着只会让后续 removeAll 去操作一个已经作废的容器
        myGraphics.clear()
        markerGraphic = null
        rebuildRuns()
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
                // 断段处补一条虚线：只在“确实断开了”时画，第一个点（points.size == 1）不画
                if (newSegment && points.size >= 2) {
                    addConnector(points[points.size - 2], point)
                }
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

    /**
     * 标出第 [index] 个点（圆环标志）。
     *
     * 气泡在界面上会跟着地图走，但“到底指哪一颗点”需要地图上有个锚点。标志用两个圆环
     * 叠出来的对比色（深色外圈 + 白色内圈），在任何底图上都看得见。
     */
    fun showPointMarker(index: Int): Boolean {
        if (index !in points.indices) {
            return false
        }
        markerIndex = index
        drawMarker()
        return true
    }

    /** 收掉标志；没有标志时什么都不做。 */
    fun clearPointMarker() {
        markerIndex = -1
        markerGraphic?.let { graphic ->
            runCatching { markerOverlay.graphics.remove(graphic) }
        }
        markerGraphic = null
    }

    private fun drawMarker() {
        markerGraphic?.let { graphic ->
            markerOverlay.graphics.remove(graphic)
            markerGraphic = null
        }
        val point = points.getOrNull(markerIndex) ?: return
        val symbol = SimpleMarkerSymbol(
            SimpleMarkerSymbolStyle.Circle,
            Color(MARKER_FILL_COLOR),
            MARKER_SIZE,
        ).apply {
            outline = SimpleLineSymbol(SimpleLineSymbolStyle.Solid, Color(MARKER_OUTLINE_COLOR), MARKER_OUTLINE_WIDTH)
        }
        val graphic = Graphic(
            Point(point.longitude, point.latitude, spatialReference),
            symbol,
        )
        // 画在专用层：与线段重叠时永远压在线上，不会被后重画的线盖住。
        // 也**不**进 `myGraphics`——那个列表是“本层加进共享轨迹层”的图形，混进别的层的对象
        // 会让 `overlay.graphics.removeAll(myGraphics)` 去删不在该层里的图形
        markerOverlay.graphics.add(graphic)
        markerGraphic = graphic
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
        // 标志在共享的标志层上：只摘自己那一个。整层 clear() 会把**其它轨迹**的圆环一起清掉，
        // 而它们的 `markerIndex` 还留着，之后重建色级段时又会凭它画一个没有气泡的孤立圆环
        clearPointMarker()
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
        rebuildConnectors()
        // 重建会撤掉全部图形（含标志）：位置没变的话把它补回来
        if (markerIndex >= 0) {
            drawMarker()
        }
    }

    /**
     * 段与段之间的虚线连接（与桌面 `GpxMapView.LoadGpxAsync` 同一口径）。
     *
     * 为什么要有：断段本身是对的（地铁断档、停止后续记），但**只断开不说明**会让轨迹看起来
     * 像“断成两截的两条轨迹”。桌面在那里画一条浅灰虚线，语义是“这里确实断开了，但仍是同一趟”。
     * 线宽比主轨迹细、颜色更淡，因为它不是轨迹本身。
     *
     * 但**跨半个地球的假跳不连**：`breaks` 里既有“同一来源的 5 分钟断档”，也有“换来源且相距
     * 很远”的坐标事故（模拟器上 fused 报加州、gps 在杭州）。后者连一条 3dp 的线就是横贯全屏
     * 的一道虚线，且它本来就不是“同一趟的两截”。
     */
    private fun rebuildConnectors() {
        for (index in 1 until points.size) {
            if (breaks.getOrElse(index) { false }) {
                addConnector(points[index - 1], points[index])
            }
        }
    }

    /** 画一条连接两个端点的虚线；少于两个点时什么都不做。 */
    private fun addConnector(from: GeoPoint, to: GeoPoint) {
        val distance = TrackMath.distanceMeters(from.latitude, from.longitude, to.latitude, to.longitude)
        if (distance > MAX_CONNECTOR_METERS) {
            // 5 分钟断档按客机 250 m/s 算也才 75 km，超过这个量级只能是坐标事故
            return
        }
        val builder = PolylineBuilder(spatialReference)
        builder.addPoint(from.longitude, from.latitude)
        builder.addPoint(to.longitude, to.latitude)
        val symbol = SimpleLineSymbol(SimpleLineSymbolStyle.Dash, Color(DASH_COLOR), DASH_LINE_WIDTH)
        val graphic = Graphic(builder.toGeometry(), symbol)
        overlay.graphics.add(graphic)
        myGraphics += graphic
    }

    /**
     * 开一段：一条折线、一个 Graphic、一种颜色。
     *
     * 取色要带上归并倍数：`level` 是**归并后**的色级（段数超限时被除以 [levelDivisor]），
     * 而色带仍是 32 档，不换算回去就只剩最慢那一小段颜色（见 [TrackPalette.fractionForLevel]）。
     */
    private fun startRun(level: Int): TrackRun {
        val builder = PolylineBuilder(spatialReference)
        val symbol = SimpleLineSymbol(
            SimpleLineSymbolStyle.Solid,
            Color(TrackPalette.colorAt(TrackPalette.fractionForLevel(level, levelDivisor))),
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
        /** 折线线宽（dp），与现版 GPX 轨迹一致。 */
        const val TRACK_LINE_WIDTH = 6f

        /** 段间虚线的颜色：浅灰，比主轨迹淡——它不是轨迹本身，只是“这里断开了”的说明。 */
        const val DASH_COLOR = 0xFFBDBDBD.toInt()

        /** 段间虚线的线宽：比主轨迹细，避免被子当成另一条轨迹。 */
        const val DASH_LINE_WIDTH = 3f

        /**
         * 超过这么远的断口不画虚线。
         *
         * 5 分钟断档按客机 250 m/s 算也只有 75 km；再往上就是换来源造成的坐标事故
         * （加州 ↔ 杭州那种），连起来会是一条横贯全屏的假线。
         */
        const val MAX_CONNECTOR_METERS = 500_000.0

        /** 选中点标志：深色外圈 + 白色填充，浅底深底都看得见。 */
        const val MARKER_FILL_COLOR = 0xFFFFFFFF.toInt()
        const val MARKER_OUTLINE_COLOR = 0xFF1D8348.toInt()

        /** 标志直径（dp）：比普通轨迹点大一圈，但别大到盖住整段线。 */
        const val MARKER_SIZE = 14f

        const val MARKER_OUTLINE_WIDTH = 3f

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
