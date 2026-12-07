package com.fshake.mapboard.ui.track

import com.fshake.mapboard.domain.track.ProfileAxis
import com.fshake.mapboard.domain.track.ProfileSample
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 一根轴的刻度。
 *
 * [min]/[max] 被拉齐到刻度步长的整数倍，否则最外两条网格线会压在画布边框上、标签被裁掉。
 */
data class ChartTicks(
    val min: Double,
    val max: Double,
    val ticks: List<Double>,
) {
    val span: Double get() = max - min
}

/**
 * 图表的纯几何：值域到像素、刻度、游标位置。
 *
 * 抽出来的理由与 `ChartMath` 这个名字无关——是因为这些换算错了，画面上只是“看着有点歪”，
 * 靠肉眼验收根本发现不了；放到单测里就能钉住“最小值落在底边、最大值落在顶边”。
 */
object ChartMath {

    /**
     * 给一段值域挑“好看”的刻度：步长只取 1/2/5×10^k。
     *
     * 直接用 值域/4 当步长会得到 3.7、7.4 这种刻度，一屏数字没一个整的。
     */
    fun ticks(min: Double, max: Double, target: Int = 4): ChartTicks {
        var lower = min
        var upper = max
        if (!lower.isFinite() || !upper.isFinite()) {
            lower = 0.0
            upper = 1.0
        }
        if (upper < lower) {
            val swap = lower
            lower = upper
            upper = swap
        }
        if (upper - lower <= 0.0) {
            // 一条完全平直的数据：给一点上下留白，否则曲线正好压在边框上
            val padding = if (abs(upper) < 1e-9) 1.0 else abs(upper) * 0.1
            lower -= padding
            upper += padding
        }
        val step = niceStep((upper - lower) / target.coerceAtLeast(2))
        val alignedMin = floor(lower / step) * step
        val alignedMax = ceil(upper / step) * step
        val count = ((alignedMax - alignedMin) / step).roundToInt() + 1
        if (count !in 2..40) {
            // 步长与值域对不上时的兜底：只画两端，宁可少画也不画一屏糊住的线
            return ChartTicks(lower, upper, listOf(lower, upper))
        }
        return ChartTicks(alignedMin, alignedMax, (0 until count).map { alignedMin + it * step })
    }

    /**
     * 时间轴的刻度步长取整到人读得懂的档位：秒、分钟、小时。
     *
     * 走 [ticks] 那套 1/2/5 会得到 33 分 20 秒 这种标签——数学上整齐，时间上不整齐。
     */
    fun timeTicks(minMillis: Long, maxMillis: Long, target: Int = 4): ChartTicks {
        val lower = minOf(minMillis, maxMillis).coerceAtLeast(0L)
        val upper = maxOf(minMillis, maxMillis)
        val span = (upper - lower).coerceAtLeast(1L)
        val rough = span.toDouble() / target.coerceAtLeast(2)
        val step = TIME_STEPS_MS.firstOrNull { it >= rough } ?: TIME_STEPS_MS.last()
        val alignedMin = (lower / step) * step
        var alignedMax = ceil(upper.toDouble() / step) * step
        // 用 `upto` 恰好是步长整数倍时不该再往外扩一格，否则会多出一段空白轴
        if (alignedMax < upper) {
            alignedMax += step
        }
        val count = ((alignedMax - alignedMin) / step).roundToInt() + 1
        if (count !in 2..40) {
            return ChartTicks(
                min = alignedMin.toDouble(),
                max = alignedMax,
                ticks = listOf(alignedMin.toDouble(), alignedMax),
            )
        }
        return ChartTicks(
            min = alignedMin.toDouble(),
            max = alignedMax,
            ticks = (0 until count).map { (alignedMin + it * step).toDouble() },
        )
    }

    /** 样本在给定横轴口径下的横坐标（米或毫秒）。 */
    fun axisValue(sample: ProfileSample, axis: ProfileAxis): Double = when (axis) {
        ProfileAxis.DISTANCE -> sample.distanceMeters
        ProfileAxis.TIME -> sample.elapsedMillis.toDouble()
    }

    /** 值 → 0..1 的比例；值域退化时给中点，不给 NaN。 */
    fun valueFraction(value: Double, min: Double, max: Double): Float {
        val span = max - min
        if (!span.isFinite() || span <= 0.0) {
            return 0.5f
        }
        return ((value - min) / span).coerceIn(0.0, 1.0).toFloat()
    }

    /**
     * 横轴刻度。图表绘图与游标查样本**必须用同一份**：图上的游标线按 `ticks.min..max` 的比例
     * 画，查样本也得以它为基准，否则线指向的和读到的不是同一处。
     */
    fun axisTicks(samples: List<ProfileSample>, axis: ProfileAxis): ChartTicks {
        if (samples.isEmpty()) {
            return ticks(0.0, 1.0, 4)
        }
        val max = axisValue(samples.last(), axis)
        return if (axis == ProfileAxis.TIME) {
            timeTicks(0L, max.toLong().coerceAtLeast(1L), 4)
        } else {
            ticks(0.0, max, 4)
        }
    }

    /**
     * 游标比例 → 样本下标，**按横轴上的数值找最近的样本**。
     *
     * 不能用“下标比例”（`fraction * (size-1)`）：点与点之间的间距并不相等，降采样之后更不等，
     * 那样算会让游标读数取到隔壁那颗点，地图上的圆点也跟着偏。
     * [ticks] 必须是绘图用的那一份（见 [axisTicks]），否则游标线指向的位置与读数错位。
     */
    fun sampleIndexAtFraction(
        fraction: Float,
        samples: List<ProfileSample>,
        axis: ProfileAxis,
        ticks: ChartTicks,
    ): Int {
        if (samples.size <= 1) {
            return 0
        }
        val target = ticks.min + ticks.span * fraction.coerceIn(0f, 1f).toDouble()
        var low = 0
        var high = samples.size - 1
        while (low < high) {
            val middle = (low + high) / 2
            if (axisValue(samples[middle], axis) < target) {
                low = middle + 1
            } else {
                high = middle
            }
        }
        val right = low
        val left = (low - 1).coerceAtLeast(0)
        val leftGap = kotlin.math.abs(axisValue(samples[left], axis) - target)
        val rightGap = kotlin.math.abs(axisValue(samples[right], axis) - target)
        return if (leftGap <= rightGap) left else right
    }

    /**
     * 气压高差换算到海拔的同一根纵轴上。
     *
     * 库里存的气压高差是“相对本会话第一个气压读数”的，直接和 GPS 海拔画在一起，
     * 两条线的纵坐标会差着几十米（GPS 海拔的绝对零点本来就不可靠）。所以以整条轨迹
     * 第一个 GPS 海拔为基准平移；没有 GPS 海拔时退化成相对高差（基准 0）。
     */
    fun barometricAltitude(referenceMeters: Double?, relativeMeters: Double?): Double? {
        if (relativeMeters == null || !relativeMeters.isFinite()) {
            return null
        }
        return (referenceMeters ?: 0.0) + relativeMeters
    }

    private fun niceStep(rough: Double): Double {
        if (!rough.isFinite() || rough <= 0.0) {
            return 1.0
        }
        val exponent = floor(log10(rough))
        val magnitude = 10.0.pow(exponent)
        val normalized = rough / magnitude
        val nice = when {
            normalized <= 1.0 -> 1.0
            normalized <= 2.0 -> 2.0
            normalized <= 5.0 -> 5.0
            else -> 10.0
        }
        return nice * magnitude
    }

    private val TIME_STEPS_MS: LongArray = longArrayOf(
        1_000L, 2_000L, 5_000L, 10_000L, 15_000L, 30_000L,
        60_000L, 120_000L, 300_000L, 600_000L, 900_000L, 1_800_000L,
        3_600_000L, 7_200_000L, 10_800_000L, 21_600_000L, 43_200_000L, 86_400_000L,
    )
}
