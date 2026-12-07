package com.fshake.mapboard.ui.track

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 整页导出的画布尺寸：四周留白怎么摊到宽高上。
 *
 * 这段算术只有两个数，但它错了的表现是“导出图左边少一条、或者底部被裁掉一截”——
 * 在手机上看不出来，用户拿去发的时候才发现。所以单独钉住。
 */
class TrackPageGeometryTest {

    @Test
    fun paddingIsAddedOnBothSides() {
        val size = stitchedCanvasSize(contentWidth = 996, contentHeight = 3008, paddingPx = 42)!!

        assertEquals(996 + 42 * 2, size.width)
        assertEquals(3008 + 42 * 2, size.height)
    }

    @Test
    fun zeroPaddingKeepsContentSize() {
        val size = stitchedCanvasSize(contentWidth = 1080, contentHeight = 2400, paddingPx = 0)!!

        assertEquals(1080, size.width)
        assertEquals(2400, size.height)
    }

    @Test
    fun invalidInputGivesNull() {
        assertNull(stitchedCanvasSize(contentWidth = 0, contentHeight = 100, paddingPx = 10))
        assertNull(stitchedCanvasSize(contentWidth = 100, contentHeight = -1, paddingPx = 10))
        assertNull(stitchedCanvasSize(contentWidth = 100, contentHeight = 100, paddingPx = -1))
    }

    @Test
    fun scrollAdvancesOneScreenAndStopsAtBottom() {
        // 页高 2500、屏高 2000：第一屏滚到 500 就到头，不该再滚出 2500（那会抓一屏空白）
        assertEquals(500, nextScrollOffset(currentOffset = 0, screenHeight = 2000, maxScroll = 500))
        // 长页：0 → 2000 → 4000 …
        assertEquals(2000, nextScrollOffset(currentOffset = 0, screenHeight = 2000, maxScroll = 9000))
        assertEquals(4000, nextScrollOffset(currentOffset = 2000, screenHeight = 2000, maxScroll = 9000))
        // 到底就停
        assertNull(nextScrollOffset(currentOffset = 9000, screenHeight = 2000, maxScroll = 9000))
        assertNull(nextScrollOffset(currentOffset = 0, screenHeight = 0, maxScroll = 100))
    }

    @Test
    fun coverageNeedsTheWholePage() {
        // 抓了 2 屏、只覆盖 4000，而整页需要 500+2000：没抓全
        assertEquals(4000, coveredHeight(lastOffset = 2000, screenHeight = 2000))
        assertFalse(isPageCovered(coveredPx = 4000, maxScroll = 9000, screenHeight = 2000))
        // 抓到底：偏移 9000 + 一屏 2000 = 11000 ≥ 9000+2000
        assertTrue(isPageCovered(coveredPx = 11000, maxScroll = 9000, screenHeight = 2000))
        // 一块都没抓到
        assertEquals(0, coveredHeight(lastOffset = null, screenHeight = 2000))
        assertFalse(isPageCovered(coveredPx = 0, maxScroll = 0, screenHeight = 0))
    }
}
