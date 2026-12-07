package com.fshake.mapboard.ui.track

/** 像素尺寸。放在这里而不是用 `android.util.Size`：导出几何要能在纯 JVM 单测里跑。 */
data class PixelSize(val width: Int, val height: Int)

/**
 * 整页导出画布的尺寸：内容四周各留 [paddingPx]。
 *
 * 为什么要在拼接时留边：抓图范围是正文滚动区的**内框**（页面自身的 16dp 页边距在容器上，
 * 报出来的坐标是内边距之内），所以直接把抓到的块贴到画布上，文字就顶在图的最外沿——
 * 用户拿到的是一张四周没有留白的图。
 *
 * 参数不成立（尺寸非正、边距为负）时返回 null，由调用方当成“这次没导出成”。
 */
fun stitchedCanvasSize(contentWidth: Int, contentHeight: Int, paddingPx: Int): PixelSize? {
    if (contentWidth <= 0 || contentHeight <= 0 || paddingPx < 0) {
        return null
    }
    return PixelSize(
        width = contentWidth + paddingPx * 2,
        height = contentHeight + paddingPx * 2,
    )
}

/**
 * 逐屏抓图时下一屏该滚到哪；null = 已经到底，不用再抓。
 *
 * 每次前进一屏，最后一屏对齐到底（`maxScroll`），这样不会多抓一屏全是空白的内容。
 * [screenHeight] 非正时也返回 null——没有可视高度就无从抓。
 */
fun nextScrollOffset(currentOffset: Int, screenHeight: Int, maxScroll: Int): Int? {
    if (screenHeight <= 0 || currentOffset >= maxScroll) {
        return null
    }
    return minOf(currentOffset + screenHeight, maxScroll)
}

/**
 * 已经抓到的像素覆盖到哪一行。
 *
 * 最后一块的偏移加上一屏高就是覆盖到的高度；一块都没抓到时是 0。
 * 这是“有没有抓全”的判据的一半，另一半见 [isPageCovered]。
 */
fun coveredHeight(lastOffset: Int?, screenHeight: Int): Int {
    if (lastOffset == null || screenHeight <= 0) {
        return 0
    }
    return lastOffset + screenHeight
}

/**
 * 整页是否抓全：覆盖到的高度必须够到“最大滚动量 + 一屏”。
 *
 * 不能用 `pieces.isNotEmpty()` 当判据：中途某次抓图失败会直接 break，前面几屏照样在手里，
 * 那样拼出来的长图底部缺一截，却会写进相册并报成功。
 */
fun isPageCovered(coveredPx: Int, maxScroll: Int, screenHeight: Int): Boolean {
    if (screenHeight <= 0) {
        return false
    }
    return coveredPx >= maxScroll + screenHeight
}
