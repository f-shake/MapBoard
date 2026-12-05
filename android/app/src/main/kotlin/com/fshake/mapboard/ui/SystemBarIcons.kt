package com.fshake.mapboard.ui

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/**
 * 设置状态栏图标的明暗。
 *
 * [lightIcons] 为 false 时用白色图标（地图底下是深色影像），为 true 时用深色图标
 * （空工程、加载中这些浅色底上白色图标看不见）。
 *
 * 离开页面时还原成原来的值，避免影响其它页面与系统界面。
 */
@Composable
fun SystemBarIcons(lightIcons: Boolean) {
    val view = LocalView.current
    val window = view.context.findActivity()?.window ?: return
    DisposableEffect(lightIcons) {
        val controller = WindowCompat.getInsetsController(window, view)
        val previousLight = controller.isAppearanceLightStatusBars
        val previousLightNav = controller.isAppearanceLightNavigationBars
        controller.isAppearanceLightStatusBars = lightIcons
        controller.isAppearanceLightNavigationBars = lightIcons
        onDispose {
            controller.isAppearanceLightStatusBars = previousLight
            controller.isAppearanceLightNavigationBars = previousLightNav
        }
    }
}

/**
 * 从 Compose 的 context 往上找 Activity。
 *
 * `LocalContext` 在主题包装里常常是 `ContextThemeWrapper`，直接 `as Activity` 会崩。
 */
private tailrec fun Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
