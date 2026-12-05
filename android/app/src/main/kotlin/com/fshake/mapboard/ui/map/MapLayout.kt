package com.fshake.mapboard.ui.map

/**
 * 地图页浮层的摆法。
 *
 * 手机竖屏：功能栏贴在底部通栏，地图操作（放大/缩小/定位）在右下悬浮。
 * 平板/横屏：功能栏收成右下角的胶囊，依然在底部；地图操作仍在右下。
 *
 * 判定与功能无关、只管“够不够宽/是不是横着”，所以是纯函数，单测直接给两对数即可。
 */
object MapLayout {

    const val BREAKPOINT_DP: Int = 600

    /** true = 手机竖屏，用底部通栏。 */
    fun useBottomBar(screenWidthDp: Int, screenHeightDp: Int): Boolean =
        screenWidthDp < BREAKPOINT_DP && screenWidthDp <= screenHeightDp
}
