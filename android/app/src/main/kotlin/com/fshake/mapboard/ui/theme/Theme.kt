package com.fshake.mapboard.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable

/**
 * 应用主题。
 *
 * 固定墨绿，不接 dynamicColor（系统取色会破坏品牌色）；深色跟随系统。
 * 字体与圆角分别来自 MbTypography / MbShapes，组件里不再覆盖。
 */
@Composable
fun MapBoardTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) MbDarkColorScheme else MbLightColorScheme,
        typography = MbTypography,
        shapes = MbShapes,
        content = content,
    )
}
