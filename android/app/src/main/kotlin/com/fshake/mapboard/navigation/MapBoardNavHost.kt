package com.fshake.mapboard.navigation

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
