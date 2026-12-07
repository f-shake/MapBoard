package com.fshake.mapboard.ui.settings

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.fshake.mapboard.MainActivity
import com.fshake.mapboard.data.map.MapRepositoryImpl
import com.fshake.mapboard.ui.theme.MapBoardTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * 设置页：独立 Activity，走系统任务栈（用户 2026-12-07 要求）。
 *
 * 以前是地图页上的 ModalBottomSheet：好处是地图留在组合里，坏处是设置内容越堆越多，
 * 抽屉高度一直不够用、数字输入框还会被键盘顶。改成独立页后，滚动、状态栏、返回键都交给系统，
 * 与轨迹详情页是同一套做法。
 *
 * 返回时地图页通常不重建：新 Activity 盖上去只是让地图页 onPause/onStop，组合还在
 * （`MapScreen` 在 ON_PAUSE 里只做 `saveState()`）。
 *
 * “跟随位置”的开关作用在蓝点上，状态由地图侧的 [MapRepositoryImpl] 持有。本页只读它的
 * `followEnabled`、开关时写回——地图页继续活着，那边的收集器会把真值同步给轨迹页。
 */
@AndroidEntryPoint
class SettingsActivity : ComponentActivity() {

    @Inject
    lateinit var mapRepository: MapRepositoryImpl

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MapBoardTheme {
                val follow by mapRepository.followEnabled.collectAsState()
                SettingsScreen(
                    onBack = { finish() },
                    onOpenDiagnostics = { openDiagnostics() },
                    followEnabled = follow,
                    onToggleFollow = { enabled -> mapRepository.setFollowEnabled(enabled) },
                )
            }
        }
    }

    /**
     * 诊断页仍在地图页的导航图里：带着“打开诊断”的请求把地图页拉回来，再关掉本页。
     *
     * 不在这里直接 finish 再启动：CLEAR_TOP 会先清掉本页，finish 只是兜底（例如地图页
     * 已经被系统回收、这次是冷启动新建）。
     */
    private fun openDiagnostics() {
        startActivity(MainActivity.openDiagnosticsIntent(this))
        finish()
    }

    companion object {
        /** 从地图页底栏打开设置。 */
        fun intent(context: Context): Intent = Intent(context, SettingsActivity::class.java)
    }
}
