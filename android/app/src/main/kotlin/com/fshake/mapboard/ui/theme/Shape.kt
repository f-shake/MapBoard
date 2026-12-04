package com.fshake.mapboard.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * 圆角档位：4 / 6 / 10 / 14 / 20 dp。
 *
 * 组件里禁止再写自定义 RoundedCornerShape：按钮用 small，区块用 medium，对话框用 large。
 */
object MbCorners {
    val extraSmall = 4.dp
    val small = 6.dp
    val medium = 10.dp
    val large = 14.dp
    val extraLarge = 20.dp

    /** 五档全量，顺序固定，主题单测按这个顺序断言。 */
    val all = listOf(extraSmall, small, medium, large, extraLarge)
}

/** Material3 的 Shapes，五档与 [MbCorners] 一一对应。 */
val MbShapes: Shapes = Shapes(
    extraSmall = RoundedCornerShape(MbCorners.extraSmall),
    small = RoundedCornerShape(MbCorners.small),
    medium = RoundedCornerShape(MbCorners.medium),
    large = RoundedCornerShape(MbCorners.large),
    extraLarge = RoundedCornerShape(MbCorners.extraLarge),
)
