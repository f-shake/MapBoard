package com.fshake.mapboard.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * 语义色板（浅色口径）。
 *
 * 组件优先用 MaterialTheme.colorScheme；这里只保留需要直接取色的令牌，
 * 也作为主题单测的断言入口。深色对应值见 `Color.kt` 的 `MbDarkColorScheme`。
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

/**
 * 地图浮层的统一外观令牌。
 *
 * 地图上的浮层（工具栏、浮条、工程名、气泡）如果各写各的圆角与不透明度，看起来就像
 * 从不同 App 里抠出来的控件拼在一起。这里把“表面色 + 细边框 + 圆角 + 阴影”收成一套，
 * 组件只能引用它，不再自己写数字。
 */
object MbFloat {
    /** 表面色不透明度：太低会透出底图文字，太高又像一块死板的白板。 */
    const val SURFACE_ALPHA = 0.92f

    val borderWidth = 1.dp

    val elevation = 2.dp
}

/** 控件尺寸：工具栏按钮、图标、主按钮高度。 */
object MbControl {
    val iconSize = 24.dp

    /** 主/次按钮高度：44 是“手指能稳点住”的下限，再矮野外戴手套点不准。 */
    val primaryHeight = 44.dp

    val secondaryHeight = 40.dp
}
