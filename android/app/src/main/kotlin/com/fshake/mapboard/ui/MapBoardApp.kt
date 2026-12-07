package com.fshake.mapboard.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.fshake.mapboard.R
import com.fshake.mapboard.logging.CrashReportStore
import com.fshake.mapboard.navigation.DiagnosticsRoute
import com.fshake.mapboard.navigation.MapBoardNavHost
import com.fshake.mapboard.navigation.MapRoute
import com.fshake.mapboard.ui.crash.CrashReportDialog
import timber.log.Timber

/**
 * 应用外壳：导航 + 启动时的崩溃提示 + 双击返回退出。
 *
 * 崩溃文件在首次组合时消费一次（读成功后立刻改名为 .shown），所以旋转或再次启动都不会重复弹；
 * 用户关掉提示后本次进程内不再出现。
 *
 * 双击返回退出**只在根目的地（地图页）生效**：设置/诊断/属性表这些子页面必须让 NavHost
 * 正常 `popBackStack()`，否则按返回会变成“再按一次退出应用”并直接退掉整个应用。
 * 根目的地要让 NavHost 的返回语义停用，否则它先把返回吃掉、根 `BackHandler` 永远收不到
 * （2026-12-05 MI 6 实测）。
 */
@Composable
fun MapBoardApp(
    crashReportStore: CrashReportStore,
    onExitRequested: () -> Unit,
    modifier: Modifier = Modifier,
    openMapRequest: Int = 0,
    /** 桌面快捷方式“开始轨迹”的请求序号；由 `MapScreen` 自己消费。 */
    startTrackRequest: Int = 0,
    /** 桌面快捷方式“停止轨迹”的请求序号。 */
    stopTrackRequest: Int = 0,
    /** 桌面快捷方式“继续上次”的请求序号。 */
    resumeTrackRequest: Int = 0,
    /** 设置页（独立 Activity）请求回到地图页并打开诊断页。 */
    openDiagnosticsRequest: Int = 0,
) {
    val navController = rememberNavController()
    val currentEntry by navController.currentBackStackEntryAsState()
    val isRoot = currentEntry?.destination?.route == MapRoute::class.qualifiedName

    // 点轨迹通知要回到地图页：把子页面全部弹掉，回到根目的地
    LaunchedEffect(openMapRequest) {
        if (openMapRequest > 0 && !isRoot) {
            navController.popBackStack(MapRoute, inclusive = false)
        }
    }

    // 设置页里点“诊断”：地图页被 CLEAR_TOP 提到前台，这里负责导航。已经在诊断页时不重复压栈
    LaunchedEffect(openDiagnosticsRequest) {
        val alreadyThere = currentEntry?.destination?.route == DiagnosticsRoute::class.qualifiedName
        if (openDiagnosticsRequest > 0 && !alreadyThere) {
            navController.navigate(DiagnosticsRoute)
        }
    }

    DisposableEffect(navController, isRoot) {
        navController.enableOnBackPressed(!isRoot)
        onDispose { navController.enableOnBackPressed(true) }
    }

    val pendingCrash = remember { crashReportStore.takePending() }
    var crashDialogDismissed by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val exitBackTracker = remember { ExitBackTracker() }

    Box(modifier = modifier.fillMaxSize()) {
        // 只在根目的地接管返回；子页面交给 NavHost 的 popBackStack。
        //
        // 必须写在 NavHost **之前**：Compose 的返回回调按组合顺序后者优先，地图页里的
        // “编辑中取消”“选中时清选中”都是 NavHost 内部组合的；这个根处理器若写在后面，
        // 它会先吃掉返回，编辑中按返回就变成“再按一次退出应用”（2026-12-06 小米6 实测）。
        BackHandler(enabled = isRoot) {
            val exit = exitBackTracker.onBackPressed()
            Timber.i("返回键：%s", if (exit) "退出" else "等待第二次")
            if (exit) {
                onExitRequested()
            } else {
                Toast.makeText(context, R.string.app_exit_hint, Toast.LENGTH_SHORT).show()
            }
        }
        MapBoardNavHost(
            navController = navController,
            startTrackRequest = startTrackRequest,
            stopTrackRequest = stopTrackRequest,
            resumeTrackRequest = resumeTrackRequest,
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
