package com.fshake.mapboard.ui.map

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 地图页浮层形态的判定：手机竖屏用底部通栏，其余用右下胶囊。
 *
 * 判定是纯函数，所以这里只给两对数——真机上的摆放由截图验。
 */
class MapLayoutTest {

    @Test
    fun phonePortraitUsesBottomBar() {
        // 常见手机竖屏：411×914 dp
        assertTrue(MapLayout.useBottomBar(screenWidthDp = 411, screenHeightDp = 914))
    }

    @Test
    fun phoneLandscapeUsesFloatingBar() {
        assertTrue(!MapLayout.useBottomBar(screenWidthDp = 914, screenHeightDp = 411))
    }

    @Test
    fun tabletPortraitUsesFloatingBar() {
        assertTrue(!MapLayout.useBottomBar(screenWidthDp = 720, screenHeightDp = 1152), "平板 ≥600dp 用浮条")
    }

    @Test
    fun splitScreenNarrowLandscapeUsesFloatingBar() {
        // 分屏后的窄横窗（宽 < 600 且宽 > 高）走浮条：竖着没空间时底栏会吃掉大块地图
        assertTrue(!MapLayout.useBottomBar(screenWidthDp = 500, screenHeightDp = 420))
    }

    @Test
    fun splitScreenNarrowPortraitUsesBottomBar() {
        assertTrue(MapLayout.useBottomBar(screenWidthDp = 500, screenHeightDp = 600))
    }

    @Test
    fun breakpointIsSixHundredDp() {
        assertTrue(!MapLayout.useBottomBar(screenWidthDp = 600, screenHeightDp = 1200))
        assertTrue(MapLayout.useBottomBar(screenWidthDp = 599, screenHeightDp = 1200))
    }
}
