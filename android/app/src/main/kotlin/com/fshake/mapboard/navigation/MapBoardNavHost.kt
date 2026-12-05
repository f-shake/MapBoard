package com.fshake.mapboard.navigation

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.fshake.mapboard.ui.attribute.AttributeTableScreen
import com.fshake.mapboard.ui.diagnostics.DiagnosticsScreen
import com.fshake.mapboard.ui.map.KEY_LOCATE_LAYER
import com.fshake.mapboard.ui.map.KEY_LOCATE_OBJECT
import com.fshake.mapboard.ui.map.MapScreen
import com.fshake.mapboard.ui.settings.SettingsScreen

/**
 * 应用的 NavHost 装配。
 *
 * 属性表的“定位”通过前一个返回栈条目的 savedStateHandle 回传参数，
 * 再 popBackStack 回到地图——比再塞一个共享 ViewModel 简单，也不怕进程重建。
 */
@Composable
fun MapBoardNavHost(
    navController: NavHostController,
    modifier: Modifier = Modifier,
) {
    NavHost(
        navController = navController,
        startDestination = MapRoute,
        modifier = modifier,
        // Navigation Compose 的默认转场是淡入淡出（700ms），看起来像“渐隐渐现”，
        // 和 Android 原生页面“从右滑入”的观感差很远。这里给一个短距离滑入 + 淡入（220ms）：
        // 有方向感，又不会让地图页每次都整块平移。
        enterTransition = {
            slideInHorizontally(animationSpec = tween(220), initialOffsetX = { it / 5 }) +
                fadeIn(animationSpec = tween(220))
        },
        exitTransition = { fadeOut(animationSpec = tween(160)) },
        popEnterTransition = { fadeIn(animationSpec = tween(160)) },
        popExitTransition = {
            slideOutHorizontally(animationSpec = tween(220), targetOffsetX = { it / 5 }) +
                fadeOut(animationSpec = tween(220))
        },
    ) {
        composable<MapRoute> { entry ->
            MapScreen(
                onOpenSettings = { navController.navigate(SettingsRoute) },
                onOpenAttributeTable = { layerId, layerName ->
                    navController.navigate(AttributeTableRoute(layerId, layerName))
                },
                savedStateHandle = entry.savedStateHandle,
            )
        }
        composable<DiagnosticsRoute> {
            DiagnosticsScreen(onBack = { navController.popBackStack() })
        }
        composable<SettingsRoute> {
            SettingsScreen(
                onBack = { navController.popBackStack() },
                onOpenDiagnostics = { navController.navigate(DiagnosticsRoute) },
            )
        }
        composable<AttributeTableRoute> {
            AttributeTableScreen(
                onBack = { navController.popBackStack() },
                onLocate = { layerId, objectId ->
                    navController.previousBackStackEntry?.savedStateHandle?.set(KEY_LOCATE_LAYER, layerId)
                    navController.previousBackStackEntry?.savedStateHandle?.set(KEY_LOCATE_OBJECT, objectId)
                    navController.popBackStack()
                },
            )
        }
    }
}
