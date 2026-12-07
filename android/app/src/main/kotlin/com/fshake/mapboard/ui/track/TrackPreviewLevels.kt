package com.fshake.mapboard.ui.track

/**
 * 预览图色级的后处理：前向填充 → 窗口中值 → 归并。
 *
 * 这三步都是纯数组运算，抽出来是为了能单测：预览图的问题（斑驳、碎段、开头一片蓝）
 * 在截图上很难一眼判定，而它们全是下标运算。
 */

/**
 * 前向填充：`-1`（这个点没被剖面采样到）沿用前一个已知色级；开头连续未知时用 [fallback]。
 *
 * 为什么不能把未知补成 0：0 是“最慢”的深蓝，降采样会漏掉大部分点，一补 0 整条线就成了
 * 蓝红交替的斑驳样子（用户 2026-12-07 指出）。
 */
fun forwardFillLevels(raw: IntArray, fallback: Int): IntArray {
    var carried = raw.firstOrNull { it >= 0 } ?: fallback
    return IntArray(raw.size) { index ->
        val level = raw[index]
        if (level >= 0) {
            carried = level
            level
        } else {
            carried
        }
    }
}

/**
 * 窗口中值：半径 [radius]，窗口在两端截断（取窗口内第 `size/2` 个）。
 *
 * 抖动会让两个点就换一次色，画出来是一串碎段（用户 2026-12-07 指出“斑斑驳驳”）。
 * 用中值而不是均值：均值会把色级推到两档之间，归并之后一样会跳。
 */
fun medianLevels(levels: IntArray, radius: Int): IntArray {
    if (levels.isEmpty() || radius <= 0) {
        return levels.copyOf()
    }
    return IntArray(levels.size) { index ->
        val from = (index - radius).coerceAtLeast(0)
        val to = (index + radius).coerceAtMost(levels.size - 1)
        (from..to).map { levels[it] }.sorted()[(to - from) / 2]
    }
}

/** 按 [step] 归并色级（与主地图 `TrackLayer` 的归并倍数一致）。 */
fun mergeLevels(levels: IntArray, step: Int): IntArray {
    if (step <= 1) {
        return levels.copyOf()
    }
    return IntArray(levels.size) { levels[it] / step }
}
