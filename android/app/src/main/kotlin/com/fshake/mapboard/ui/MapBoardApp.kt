package com.fshake.mapboard.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.navigation.compose.rememberNavController
import com.fshake.mapboard.BuildInfo
import com.fshake.mapboard.logging.CrashReportStore
import com.fshake.mapboard.navigation.MapBoardNavHost
import com.fshake.mapboard.ui.crash.CrashReportDialog

/**
 * 应用外壳：导航 + 启动时的崩溃提示。
 *
 * 崩溃文件在首次组合时消费一次（读成功后立刻改名为 .shown），所以旋转或再次启动都不会重复弹；
 * 用户关掉提示后本次进程内不再出现。
 */
@Composable
fun MapBoardApp(
    buildInfo: BuildInfo,
    crashReportStore: CrashReportStore,
    modifier: Modifier = Modifier,
    onOpenSpike: (() -> Unit)? = null,
) {
    val navController = rememberNavController()
    val pendingCrash = remember { crashReportStore.takePending() }
    var crashDialogDismissed by rememberSaveable { mutableStateOf(false) }

    Box(modifier = modifier.fillMaxSize()) {
        MapBoardNavHost(
            navController = navController,
            buildInfo = buildInfo,
            onOpenSpike = onOpenSpike,
        )
        val report = pendingCrash
        if (report != null && !crashDialogDismissed) {
            CrashReportDialog(
                report = report,
                onDismiss = { crashDialogDismissed = true },
            )
        }
    }
}
