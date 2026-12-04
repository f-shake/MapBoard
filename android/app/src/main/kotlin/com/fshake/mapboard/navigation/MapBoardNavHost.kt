package com.fshake.mapboard.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.fshake.mapboard.BuildInfo
import com.fshake.mapboard.ui.diagnostics.DiagnosticsScreen
import com.fshake.mapboard.ui.map.MapScreen

/**
 * 应用的 NavHost 装配。
 *
 * 只声明稳定路由；地图探针是 debug 源集的独立 Activity，经文字按钮启动，
 * 所以这里不需要任何 debug 类型，release 也没有探针入口。
 */
@Composable
fun MapBoardNavHost(
    navController: NavHostController,
    buildInfo: BuildInfo,
    onOpenSpike: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    NavHost(
        navController = navController,
        startDestination = MapRoute,
        modifier = modifier,
    ) {
        composable<MapRoute> {
            MapScreen(
                buildInfo = buildInfo,
                onOpenDiagnostics = { navController.navigate(DiagnosticsRoute) },
                onOpenSpike = onOpenSpike,
            )
        }
        composable<DiagnosticsRoute> {
            DiagnosticsScreen(
                onBack = { navController.popBackStack() },
                onOpenSpike = onOpenSpike,
            )
        }
    }
}
