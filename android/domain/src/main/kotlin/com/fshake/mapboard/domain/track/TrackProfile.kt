package com.fshake.mapboard.domain.track

import com.fshake.mapboard.domain.model.SpeedScale
import com.fshake.mapboard.domain.model.TrackPoint

/** 横轴口径：累计里程，或经过的时间。 */
enum class ProfileAxis {
    DISTANCE,
    TIME,
}

/**
 * 曲线上的一颗样本（已平滑、已降采样）。
 *
 * [sourceIndex] 是它在 `TrackGeometry.points` 里的原始下标：降采样之后曲线上的点不再是
 * 库里那颗点，但“拖游标时地图上该亮哪一颗”仍必须指回原始点——丢了它，高亮就会指到错位的
 * 位置，而且不会报错，只是“看着有点偏”。
 *
 * [speedMps]/[altitudeMeters] 为 null 表示该点没有可信读数：画曲线时在那里断口，
 * 不能当成 0 画一条贴着底边的假线。
 */
data class ProfileSample(
    val sourceIndex: Int,
    val distanceMeters: Double,
    val elapsedMillis: Long,
    val speedMps: Double?,
    val altitudeMeters: Double?,
    val pressureRelativeMeters: Double?,
    val breaksBefore: Boolean,
)

/**
 * 一条轨迹覆盖的经纬度范围（四值边界）。
 *
 * 轨迹页不再显示“末点的经纬度”：一颗点说明不了这条轨迹在哪，而且末点常常是家门口那一下。
 * 边界框才是这条轨迹的位置摘要。
 */
data class TrackBounds(
    val minLongitude: Double,
    val minLatitude: Double,
    val maxLongitude: Double,
    val maxLatitude: Double,
)

/**
 * 一条轨迹的剖面，交给界面直接画。
 *
 * 平滑与降采样都在 [TrackProfileBuilder] 里做完：界面只做“值→像素”的换算。
 * 放在领域层是为了能单测——平滑窗口、断点、退化轴这些口径靠肉眼看图根本验不出来。
 *
 * 除了曲线本身，这里还捎带几个“必须扫全量点才算得出”的汇总值（[bounds]、[movingMillis]、
 * [movingMeters]）：它们和曲线用的是同一份点、同一份速度口径，另开一遍扫描只会让两处口径
 * 慢慢漂开。
 */
data class TrackProfile(
    val samples: List<ProfileSample>,
    val totalMeters: Double,
    val durationMillis: Long,
    val speedRangeMps: ClosedFloatingPointRange<Double>?,
    val altitudeRangeMeters: ClosedFloatingPointRange<Double>?,
    /** 配色用的色带两端（km/h，5%/95% 分位），与地图上的线同源。 */
    val speedScale: SpeedScale?,
    val hasPressure: Boolean,
    /** 默认横轴；里程不足 [TrackProfileBuilder.minDistanceForDistanceAxis] 时直接给 [ProfileAxis.TIME]。 */
    val axis: ProfileAxis,
    val decimated: Boolean,
    val sourcePointCount: Int,
    /** 整条轨迹的经纬度范围；没有点时是 null。 */
    val bounds: TrackBounds? = null,
    /**
     * 运动用时：只累计“确实在动”的那部分时间，等灯、休息、定位漂移的时段不算。
     *
     * 与 [durationMillis]（整段用时，含所有停顿）并列显示——两个数字的差就是这条轨迹
     * 到底停了多久。
     */
    val movingMillis: Long = 0L,
    /** 运动里程：与 [movingMillis] 同一段区间累计的里程。 */
    val movingMeters: Double = 0.0,
) {
    /** 运动平均速度（m/s）：运动里程 / 运动用时；没有运动时段时是 null。 */
    val movingAvgSpeedMps: Double?
        get() = if (movingMillis > 0L && movingMeters > 0.0) {
            movingMeters / (movingMillis / 1000.0)
        } else {
            null
        }

    companion object {
        /**
         * 判“在动”的速度门槛（m/s），约 1.8 km/h。
         *
         * 为什么不是 0：静止时 GPS 仍会抖出 0.1~0.4 m/s 的假速度；拿 0 当门槛，等灯的两分钟
         * 会被算进运动用时，运动平均速度就被拉低。为什么不再高：步行是 1.2 m/s 上下，
         * 再抬就把慢走的人整段抹掉了。
         */
        const val MOVING_SPEED_THRESHOLD_MPS: Double = 0.5
    }
}

/**
 * 把落库的点变成一条可画的剖面。
 *
 * 三条口径必须与既有实现一致，否则同一条轨迹会出现“图上一个样、地图上一个样”：
 * 1. 里程用 [TrackMath.cumulativeDistances]，`skipDistance` 的点不加距离；
 * 2. 速度优先取芯片报的值，缺了按相邻点位移补，再进 3 点滑动均值——与
 *    `TrackViewModel.showLoadedSession` 完全同一条路径；
 * 3. 色带用 [TrackColorScale]，输入也是那份平滑后的 km/h 序列。
 *
 * 海拔是这里唯一“多做一层”的东西：GPS 海拔的抖动比速度大得多（实测一条真实轨迹开头
 * 25 秒内低了 74 米，那是定位收敛过程），所以先按段做中值滤波压掉孤立尖刺，再走均值。
 * 中值管“单点跳变”，均值管“锯齿”，两者顺序不能反——先均值会把尖刺摊成一小片鼓包，
 * 中值就认不出它了。
 */
class TrackProfileBuilder(
    /** 降采样上限。屏幕上一张图横着也就几百 dp，1200 点已经比一个像素还密。 */
    private val decimateLimit: Int = 1200,
    private val speedSmootherWindow: Int = 3,
    private val altitudeMedianWindow: Int = 9,
    private val altitudeMeanWindow: Int = 5,
    val minDistanceForDistanceAxis: Double = 50.0,
    /** 判“在动”的速度门槛，见 [TrackProfile.MOVING_SPEED_THRESHOLD_MPS]。 */
    private val movingSpeedThresholdMps: Double = TrackProfile.MOVING_SPEED_THRESHOLD_MPS,
) {

    fun build(points: List<TrackPoint>): TrackProfile? {
        // 一颗点连不成曲线；空轨迹也不该给出一张只有坐标系的空图
        if (points.size < 2) {
            return null
        }
        val distances = TrackMath.cumulativeDistances(points)
        val elapsed = elapsedMillis(points)
        val speeds = smoothedSpeeds(points)
        val altitudes = smoothedAltitudes(points)

        val full = points.indices.map { index ->
            ProfileSample(
                sourceIndex = index,
                distanceMeters = distances[index],
                elapsedMillis = elapsed[index],
                speedMps = speeds[index],
                altitudeMeters = altitudes[index],
                pressureRelativeMeters = points[index].pressureDeltaMeters,
                breaksBefore = points[index].startsSegment,
            )
        }
        val samples = decimate(full)
        val moving = movingTotals(points, distances, elapsed, speeds)
        return TrackProfile(
            samples = samples,
            totalMeters = distances.last(),
            durationMillis = elapsed.last(),
            speedRangeMps = samples.mapNotNull { it.speedMps }
                .takeIf { it.isNotEmpty() }
                ?.let { it.min()..it.max() },
            altitudeRangeMeters = samples.mapNotNull { it.altitudeMeters }
                .takeIf { it.isNotEmpty() }
                ?.let { it.min()..it.max() },
            // 色带按**未降采样**的全量算：降采样会保留极值，但分位数对样本数敏感，
            // 拿 1200 点算出来的 5%/95% 与地图上两万点算出来的会差一点，颜色就对不上
            speedScale = if (speeds.all { it == null }) {
                null
            } else {
                TrackColorScale().scale(speeds.map { it ?: 0.0 })
            },
            hasPressure = full.any { it.pressureRelativeMeters != null },
            axis = if (distances.last() < minDistanceForDistanceAxis) {
                ProfileAxis.TIME
            } else {
                ProfileAxis.DISTANCE
            },
            decimated = samples.size < full.size,
            sourcePointCount = points.size,
            bounds = boundsOf(points),
            movingMillis = moving.first,
            movingMeters = moving.second,
        )
    }

    /** 边界框；非有限值（坏点）不参与，全坏时给 null。 */
    private fun boundsOf(points: List<TrackPoint>): TrackBounds? {
        var minLon = Double.POSITIVE_INFINITY
        var minLat = Double.POSITIVE_INFINITY
        var maxLon = Double.NEGATIVE_INFINITY
        var maxLat = Double.NEGATIVE_INFINITY
        points.forEach { point ->
            val lat = point.latitude
            val lon = point.longitude
            if (!lat.isFinite() || !lon.isFinite()) {
                return@forEach
            }
            if (lon < minLon) minLon = lon
            if (lon > maxLon) maxLon = lon
            if (lat < minLat) minLat = lat
            if (lat > maxLat) maxLat = lat
        }
        return if (maxLon >= minLon && maxLat >= minLat) {
            TrackBounds(minLon, minLat, maxLon, maxLat)
        } else {
            null
        }
    }

    /**
     * 运动用时与运动里程。
     *
     * 逐段判断（区间用终点那颗点的速度定性），三条排除规则：
     * 1. 分段起点之前那段不算——那是停止记录留下的空档，不是“在动”；
     * 2. 速度未知的点不算——宁可少给，不要拿 0 冒充“没动”把平均速度抬上去；
     * 3. 低于 [movingSpeedThresholdMps] 的区间不算。
     */
    private fun movingTotals(
        points: List<TrackPoint>,
        distances: List<Double>,
        elapsed: List<Long>,
        speeds: List<Double?>,
    ): Pair<Long, Double> {
        var millis = 0L
        var meters = 0.0
        for (index in 1 until points.size) {
            if (points[index].startsSegment) {
                continue
            }
            val speed = speeds[index] ?: continue
            if (speed < movingSpeedThresholdMps) {
                continue
            }
            millis += elapsed[index] - elapsed[index - 1]
            meters += (distances[index] - distances[index - 1]).coerceAtLeast(0.0)
        }
        return millis to meters
    }

    /**
     * 时间轴：相对首点的毫秒数，并强制单调。
     *
     * 系统时间被改过时时间戳会倒退，负的横坐标画出来就是曲线往回折。
     */
    private fun elapsedMillis(points: List<TrackPoint>): List<Long> {
        val result = ArrayList<Long>(points.size)
        val first = points.first().timeUtc.toEpochMilli()
        var previous = 0L
        points.forEach { point ->
            val value = (point.timeUtc.toEpochMilli() - first).coerceAtLeast(previous)
            result += value
            previous = value
        }
        return result
    }

    /**
     * 平滑后的速度（m/s）；null = 该点没有可信速度。
     *
     * 与地图着色同一条路径：先算 km/h（缺值补 0，因为 Esri 的线必须有颜色），
     * 再进滑动均值，色带也用这份序列算。但画曲线时空值仍然是空值——0 km/h 与
     * “不知道”在图上必须区分得出来。
     */
    private fun smoothedSpeeds(points: List<TrackPoint>): List<Double?> {
        val known = BooleanArray(points.size)
        val kmh = points.indices.map { index ->
            val point = points[index]
            val computed = if (point.skipDistance) {
                null
            } else {
                points.getOrNull(index - 1)?.let { TrackMath.speedMps(it, point) }
            }
            val mps = point.speedMps ?: computed
            if (mps != null && mps.isFinite() && mps >= 0.0) {
                known[index] = true
                mps * MPS_TO_KMH
            } else {
                0.0
            }
        }
        val smoother = SpeedSmoother(speedSmootherWindow)
        return kmh.mapIndexed { index, value ->
            val smoothed = smoother.add(value)
            if (known[index]) smoothed / MPS_TO_KMH else null
        }
    }

    /**
     * 平滑后的 GPS 海拔；null = 整条轨迹（或这一段）都没有海拔读数。
     *
     * 三遍：填洞（两端都有值才填）→ 按段中值 → 按段均值。窗口不跨分段边界：
     * 换定位来源的两段之间海拔可以差几十米，跨过去平滑会把接缝磨成一段缓坡。
     */
    private fun smoothedAltitudes(points: List<TrackPoint>): List<Double?> {
        val raw = points.map { it.altitudeMeters }
        if (raw.all { it == null }) {
            return raw
        }
        val filled = fillGaps(raw)
        val ranges = TrackRunPlan.segments(points.map { it.startsSegment })
        val median = windowFilter(filled, ranges, altitudeMedianWindow) { window -> medianOf(window) }
        return windowFilter(median, ranges, altitudeMeanWindow) { window -> window.average() }
    }

    /** 只填“两端都有值”的洞；首尾的 null 段原样保留（那里本来就没有海拔可谈）。 */
    private fun fillGaps(values: List<Double?>): List<Double?> {
        val result = values.toMutableList()
        var index = 0
        while (index < result.size) {
            if (result[index] != null) {
                index++
                continue
            }
            val start = index
            while (index < result.size && result[index] == null) index++
            val end = index // 第一个非空（或末尾）
            if (start > 0 && end < result.size) {
                val before = result[start - 1]!!
                val after = result[end]!!
                for (position in start until end) {
                    val ratio = (position - start + 1).toDouble() / (end - start + 1)
                    result[position] = before + (after - before) * ratio
                }
            }
        }
        return result
    }

    /**
     * 按段做滑动窗口，窗口在段边界处截断。
     *
     * 输入里的 null 不参与计算，输出也仍是 null（窗口内全空）；窗口长度不超过段长，
     * 免得一条 3 个点的短段被 9 点窗口整段抹成常数。
     */
    private fun windowFilter(
        values: List<Double?>,
        ranges: List<IntRange>,
        window: Int,
        reduce: (List<Double>) -> Double,
    ): List<Double?> {
        val result = MutableList<Double?>(values.size) { null }
        val half = (window.coerceAtLeast(1)) / 2
        for (range in ranges) {
            val effective = half.coerceAtMost(range.last - range.first)
            for (index in range) {
                val from = (index - effective).coerceAtLeast(range.first)
                val to = (index + effective).coerceAtMost(range.last)
                val slice = ArrayList<Double>(to - from + 1)
                for (position in from..to) {
                    values[position]?.let { slice.add(it) }
                }
                result[index] = if (slice.isEmpty()) null else reduce(slice)
            }
        }
        return result
    }

    private fun medianOf(values: List<Double>): Double {
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 1) {
            sorted[middle]
        } else {
            (sorted[middle - 1] + sorted[middle]) / 2
        }
    }

    /**
     * 降采样：每桶保留“速度最大/最小、海拔最大/最小”四个点。
     *
     * 为什么不是等距抽样或 LTTB：LTTB 需要一个纵轴序列，而这里有两组互不相关的曲线
     * （速度和海拔），挑哪一组都会漏掉另一组的尖峰。保留极值两条曲线的起伏都在，
     * 代价是桶内的中间形状更粗糙——超长轨迹（两万点以上）才走到这里，日常的几千点
     * 根本不会降采样。
     */
    private fun decimate(samples: List<ProfileSample>): List<ProfileSample> {
        if (samples.size <= decimateLimit) {
            return samples
        }
        val breakCount = samples.count { it.breaksBefore }
        val budget = decimateLimit - 2 - breakCount
        if (budget < 4) {
            // 分段太密（几乎每个点都是断点），保不出极值也保不出首尾：退化成等距抽样
            return stride(samples)
        }
        val keep = BooleanArray(samples.size)
        keep[0] = true
        keep[samples.size - 1] = true
        samples.forEachIndexed { index, sample -> if (sample.breaksBefore) keep[index] = true }
        val buckets = budget / 4
        val size = samples.size
        for (bucket in 0 until buckets) {
            val from = (bucket.toLong() * size / buckets).toInt()
            val to = ((bucket + 1).toLong() * size / buckets - 1).toInt().coerceAtMost(size - 1)
            if (to < from) continue
            markExtreme(keep, samples, from, to) { it.speedMps }
            markExtreme(keep, samples, from, to) { sample -> sample.speedMps?.let { -it } }
            markExtreme(keep, samples, from, to) { it.altitudeMeters }
            markExtreme(keep, samples, from, to) { sample -> sample.altitudeMeters?.let { -it } }
        }
        return samples.filterIndexed { index, _ -> keep[index] }
    }

    /** 在 [from]..[to] 里找 [key] 最大的那个点并标记；全空时什么也不做。 */
    private fun markExtreme(
        keep: BooleanArray,
        samples: List<ProfileSample>,
        from: Int,
        to: Int,
        key: (ProfileSample) -> Double?,
    ) {
        var bestIndex = -1
        var bestValue = Double.NEGATIVE_INFINITY
        for (index in from..to) {
            val value = key(samples[index]) ?: continue
            if (value > bestValue) {
                bestValue = value
                bestIndex = index
            }
        }
        if (bestIndex >= 0) {
            keep[bestIndex] = true
        }
    }

    /** 兜底降采样：等距取点，但首尾一定在。 */
    private fun stride(samples: List<ProfileSample>): List<ProfileSample> {
        val step = samples.size.toDouble() / decimateLimit
        val result = ArrayList<ProfileSample>(decimateLimit)
        var position = 0.0
        while (position < samples.size) {
            result += samples[position.toInt()]
            position += step
        }
        if (result.last().sourceIndex != samples.last().sourceIndex) {
            result[result.size - 1] = samples.last()
        }
        return result
    }

    private companion object {
        const val MPS_TO_KMH = 3.6
    }
}
