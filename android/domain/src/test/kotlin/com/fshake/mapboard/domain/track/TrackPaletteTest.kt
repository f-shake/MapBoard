package com.fshake.mapboard.domain.track

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 色级 → 色带位置的换算。
 *
 * 这条换算是 A7.3 第 2 条的修复点：段数超过上限时 `TrackLayer` 会把色级除以 4 压住
 * Graphic 数量，取色却仍按 32 档算比例，于是整条轨迹只剩蓝与浅蓝绿。真机实测：色带
 * 2.4~33.5 km/h 的一条轨迹，图上一条黄线红线都没有（截图逐像素统计，红色像素全在状态栏）。
 */
class TrackPaletteTest {

    @Test
    fun `uncoarsened level keeps the original band centre`() {
        // divisor = 1 时必须与旧口径 `(level + 0.5) / levels` 完全一致，否则未归并的轨迹颜色会变
        assertEquals(0.5 / 32.0, TrackPalette.fractionForLevel(0), 1e-9)
        assertEquals(7.5 / 32.0, TrackPalette.fractionForLevel(7), 1e-9)
        assertEquals(31.5 / 32.0, TrackPalette.fractionForLevel(31), 1e-9)
    }

    @Test
    fun `coarsened levels still cover the whole palette`() {
        // 归并成 8 档后，最低档仍应落在色带最左端、最高档落在最右端：
        // 不换算的话最高只到 7/32 ≈ 0.22，永远取不到琥珀与红
        val lowest = TrackPalette.fractionForLevel(0, divisor = 4)
        val highest = TrackPalette.fractionForLevel(7, divisor = 4)

        assertTrue(lowest < 0.08, "归并后的最低档应在色带最左端附近，实际 $lowest")
        assertTrue(highest > 0.92, "归并后的最高档应在色带最右端附近，实际 $highest")
        // 8 档等距铺满：相邻两档中心相距 4/32
        assertEquals(4.0 / 32.0, TrackPalette.fractionForLevel(1, divisor = 4) - lowest, 1e-9)
    }

    @Test
    fun `out of range level is clamped instead of producing a wild colour`() {
        // 负数按 0 档算：归并倍数 2 时最低档的中心是 1/32，而不是 0（那样会与“最慢”混为一谈）
        assertEquals(
            TrackPalette.fractionForLevel(0, divisor = 2),
            TrackPalette.fractionForLevel(-5, divisor = 2),
            1e-9,
        )
        assertEquals(
            TrackPalette.fractionForLevel(TrackPalette.LEVELS - 1),
            TrackPalette.fractionForLevel(999),
            1e-9,
        )
    }

    @Test
    fun `palette ends are the documented anchors`() {
        assertEquals(TrackPalette.ANCHORS.first().toLong(), TrackPalette.colorAt(0.0).toLong())
        assertEquals(TrackPalette.ANCHORS.last().toLong(), TrackPalette.colorAt(1.0).toLong())
    }
}
