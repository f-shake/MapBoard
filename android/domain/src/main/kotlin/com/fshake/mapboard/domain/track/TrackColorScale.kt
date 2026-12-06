package com.fshake.mapboard.domain.track

import com.fshake.mapboard.domain.model.SpeedScale

/**
 * 速度配色：把本节轨迹的速度分布映射到 32 级色带。
 *
 * 为什么按本节分位而不是绝对阈值：一条全程走路的轨迹，绝对阈值会让整条线落在
 * 同一档（一个颜色），着色就白做了；而不同交通方式的速度区间本来就不可比。
 * 图例里标出两端 km/h，绝对值仍然可读。
 *
 * 为什么是 32 级而不是“无级”：ArcGIS 的线符号是单色的，几何里不带颜色，
 * 没有逐顶点渐变。32 级每级色差 3%，在 4 dp 的线上已经看不出分级。
 */
class TrackColorScale(
    val levels: Int = 32,
    private val lowPercentile: Double = 0.05,
    private val highPercentile: Double = 0.95,
    private val stationaryKmh: Double = 0.5,
    private val warmupPoints: Int = 30,
) {

    /**
     * 按本节速度算色带两端。
     *
     * 静止点（< [stationaryKmh]）不参与分位：长途里一段长时间停留会把中位数压到 0，
     * 色带于是被压扁，走起来的那段反而全挤在末端。
     */
    fun scale(speedsKmh: List<Double>): SpeedScale {
        val moving = speedsKmh.filter { it.isFinite() && it >= stationaryKmh }
        if (moving.isEmpty()) {
            // 全静止：给一个**退化**区间（两端同为 0），`level()` 见 span 为 0 一律返回最慢档。
            // 不能给 `0..stationaryKmh*2` 这种“看似合理”的窄区间：那样起步后的第一颗点会被
            // 压缩到区间末端、取到最快档，线上凭空冒出一个红点，直到下一次刷新才恢复。
            return SpeedScale(minKmh = 0.0, maxKmh = 0.0, levels = levels, stationaryKmh = stationaryKmh)
        }
        val seenMin = moving.min()
        val seenMax = moving.max()
        if (moving.size < warmupPoints) {
            // 刚开始：范围会剧烈变化，用“已见 ∪ 0–10 km/h”压住第一分钟的乱跳。
            return SpeedScale(
                minKmh = minOf(seenMin, 0.0),
                maxKmh = maxOf(seenMax, 10.0),
                levels = levels,
                stationaryKmh = stationaryKmh,
            )
        }
        val sorted = moving.sorted()
        val low = percentile(sorted, lowPercentile)
        val high = percentile(sorted, highPercentile)
        val (min, max) = if (high - low < 0.1) {
            // 等速（推车走、传送带上）：分位退化，给 ±1 km/h 的窗口，免得整条一个颜色。
            val center = (high + low) / 2
            Pair((center - 0.5).coerceAtLeast(0.0), (center - 0.5).coerceAtLeast(0.0) + 1.0)
        } else {
            Pair(low, high)
        }
        return SpeedScale(minKmh = min, maxKmh = max, levels = levels, stationaryKmh = stationaryKmh)
    }

    /**
     * 一个速度落在哪一级（0 最慢）。低于静止门限的一律 0 级。
     *
     * 档数取 [SpeedScale.levels] 而不是构造参数：后者只是“默认值”，`scale()` 会把它写进
     * 模型，而调用方（例如“段数过多时归并成 8 档”）可能拿着一个档数不同的 [SpeedScale]
     * 回来取色。两处各读各的会让档位超出下游色表的边界。
     */
    fun level(speedKmh: Double, scale: SpeedScale): Int {
        val levels = scale.levels.coerceAtLeast(1)
        if (!speedKmh.isFinite() || speedKmh < scale.stationaryKmh) return 0
        val span = scale.maxKmh - scale.minKmh
        if (span <= 0.0) return 0
        val fraction = ((speedKmh - scale.minKmh) / span).coerceIn(0.0, 1.0)
        return (fraction * levels).toInt().coerceIn(0, levels - 1)
    }

    /**
     * 图例取样：[count] 个等距色块的颜色，配合两端 km/h 画图例。
     */
    fun legendColors(count: Int = 6): List<Int> {
        if (count <= 0) return emptyList()
        return (0 until count).map { index ->
            val fraction = if (count == 1) 0.5 else (index + 0.5) / count
            TrackPalette.colorAt(fraction)
        }
    }

    private fun percentile(sorted: List<Double>, fraction: Double): Double {
        if (sorted.isEmpty()) return 0.0
        if (sorted.size == 1) return sorted[0]
        val position = fraction.coerceIn(0.0, 1.0) * (sorted.size - 1)
        val lower = position.toInt()
        val upper = (lower + 1).coerceAtMost(sorted.size - 1)
        val weight = position - lower
        return sorted[lower] * (1 - weight) + sorted[upper] * weight
    }
}

/**
 * 色带本身：沿用现版（`MapBoard.Core/Util/GpxUtility.cs`）的速度着色，
 * 慢 `#54A5F6` → 中 `#FFB300` → 快 `#FF0000`，两段线性插值。
 */
object TrackPalette {

    val ANCHORS: IntArray = intArrayOf(0xFF54A5F6.toInt(), 0xFFFFB300.toInt(), 0xFFFF0000.toInt())

    /** 色带级数：与 [TrackColorScale.levels] 的默认值一致。 */
    const val LEVELS: Int = 32

    /** [fraction] 取 0（最慢）到 1（最快）。 */
    fun colorAt(fraction: Double): Int {
        val t = fraction.coerceIn(0.0, 1.0) * (ANCHORS.size - 1)
        val index = t.toInt().coerceIn(0, ANCHORS.size - 2)
        val local = t - index
        return blend(ANCHORS[index], ANCHORS[index + 1], local)
    }

    /**
     * 色级 → 色带位置；[divisor] 是段的归并倍数（1 = 未归并）。
     *
     * 为什么需要它：段数过多时 `TrackLayer` 会把色级除以 4 压住 Graphic 数，取色却仍按 32 档
     * 算比例，于是归并后的 0~7 被当成“色带最慢的前四分之一”——整条轨迹只剩蓝与浅蓝绿。
     * 2026-12-06 真机实测：色带 2.4~33.5 km/h 的一条轨迹，图上一条黄线红线都没有。
     *
     * 取该档区间的中点，[divisor] = 1 时等于原来的 `(level + 0.5) / levels`。
     */
    fun fractionForLevel(level: Int, divisor: Int = 1, levels: Int = LEVELS): Double {
        if (levels <= 0) {
            return 0.0
        }
        val span = divisor.coerceAtLeast(1)
        val position = level.coerceIn(0, levels - 1) * span + span / 2.0
        return (position / levels).coerceIn(0.0, 1.0)
    }

    private fun blend(from: Int, to: Int, fraction: Double): Int {
        val r = lerp(channel(from, 16), channel(to, 16), fraction)
        val g = lerp(channel(from, 8), channel(to, 8), fraction)
        val blue = lerp(channel(from, 0), channel(to, 0), fraction)
        val alpha = lerp(channel(from, 24), channel(to, 24), fraction)
        return (alpha shl 24) or (r shl 16) or (g shl 8) or blue
    }

    private fun channel(color: Int, shift: Int): Int = (color ushr shift) and 0xFF

    private fun lerp(from: Int, to: Int, fraction: Double): Int =
        (from + (to - from) * fraction).toInt().coerceIn(0, 255)
}
