package com.fshake.mapboard.ui.track

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * 预览图色级后处理：前向填充、中值去抖、归并。
 *
 * 这几步错了的表现是“线上一段段颜色跳”，在截图上看着像配色问题，其实是数组下标与窗口边界。
 */
class TrackPreviewLevelsTest {

    @Test
    fun forwardFillCarriesPreviousKnownLevel() {
        val raw = intArrayOf(-1, 5, -1, -1, 9, -1)

        assertArrayEquals(intArrayOf(5, 5, 5, 5, 9, 9), forwardFillLevels(raw, fallback = 0))
    }

    @Test
    fun forwardFillUsesFallbackWhenNothingIsKnown() {
        val raw = intArrayOf(-1, -1, -1)

        assertArrayEquals(intArrayOf(2, 2, 2), forwardFillLevels(raw, fallback = 2))
    }

    @Test
    fun forwardFillWithEmptyInputIsEmpty() {
        assertArrayEquals(IntArray(0), forwardFillLevels(IntArray(0), fallback = 7))
    }

    @Test
    fun medianRemovesSinglePointJitter() {
        // 中间那颗 31 是抖动：窗口半径 1 时中值把它压回 30
        val levels = intArrayOf(30, 30, 31, 30, 30)

        assertArrayEquals(intArrayOf(30, 30, 30, 30, 30), medianLevels(levels, radius = 1))
    }

    @Test
    fun medianTruncatesWindowAtBoundariesWithoutOverflow() {
        // 首尾的窗口只有两个点，取下中位数：两端各被邻点拉一把（这就是窗口法的代价——
        // 边缘点约等于拿邻居投票），但不会越界、也不会抛异常
        val levels = intArrayOf(5, 1, 1, 1, 9)

        assertArrayEquals(intArrayOf(1, 1, 1, 1, 1), medianLevels(levels, radius = 1))
    }

    @Test
    fun medianWithZeroRadiusCopiesInput() {
        val levels = intArrayOf(3, 9, 4)

        assertArrayEquals(intArrayOf(3, 9, 4), medianLevels(levels, radius = 0))
    }

    @Test
    fun mergeFoldsLevelsIntoCoarserSteps() {
        // 与主地图的 4 级归并一致：0..3 → 0，4..7 → 1
        assertArrayEquals(intArrayOf(0, 0, 1, 2), mergeLevels(intArrayOf(0, 3, 4, 11), step = 4))
    }

    @Test
    fun mergeWithStepOneKeepsLevels() {
        assertArrayEquals(intArrayOf(7, 8), mergeLevels(intArrayOf(7, 8), step = 1))
    }
}
