package com.fshake.mapboard.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * 语义色板（浅色口径）。
 *
 * 组件优先用 MaterialTheme.colorScheme；这里只保留需要直接取色的令牌，
 * 也作为主题单测的断言入口。深色对应值见 MbDarkPalette。
 */
object MbPalette {
    val Primary: Color = MbLightPrimary
    val OnPrimary: Color = MbLightOnPrimary
    val PrimaryContainer: Color = MbLightPrimaryContainer
    val OnPrimaryContainer: Color = MbLightOnPrimaryContainer
    val Secondary: Color = MbLightSecondary
    val SecondaryContainer: Color = MbLightSecondaryContainer
    val Background: Color = MbLightBackground
    val OnBackground: Color = MbLightOnBackground
    val Surface: Color = MbLightSurface
    val OnSurface: Color = MbLightOnSurface
    val SurfaceVariant: Color = MbLightSurfaceVariant
    val OnSurfaceVariant: Color = MbLightOnSurfaceVariant
    val Outline: Color = MbLightOutline
    val Error: Color = MbLightError
    val OnError: Color = MbLightOnError
}

/** 语义色板（深色口径）。 */
object MbDarkPalette {
    val Primary: Color = MbDarkPrimary
    val OnPrimary: Color = MbDarkOnPrimary
    val PrimaryContainer: Color = MbDarkPrimaryContainer
    val OnPrimaryContainer: Color = MbDarkOnPrimaryContainer
    val Secondary: Color = MbDarkSecondary
    val SecondaryContainer: Color = MbDarkSecondaryContainer
    val Background: Color = MbDarkBackground
    val OnBackground: Color = MbDarkOnBackground
    val Surface: Color = MbDarkSurface
    val OnSurface: Color = MbDarkOnSurface
    val SurfaceVariant: Color = MbDarkSurfaceVariant
    val OnSurfaceVariant: Color = MbDarkOnSurfaceVariant
    val Outline: Color = MbDarkOutline
    val Error: Color = MbDarkError
    val OnError: Color = MbDarkOnError
}

/**
 * 间距档位：4 / 8 / 12 / 16 / 24 / 32 dp。
 *
 * 页面统一 16（page），区块之间 24（section）；不要再写裸数字的 dp。
 */
object MbSpacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp

    /** 页面左右边距。 */
    val page = lg

    /** 区块之间的间距。 */
    val section = xl
}
