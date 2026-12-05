package com.fshake.mapboard

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.fshake.mapboard.logging.CrashReportStore
import com.fshake.mapboard.ui.MapBoardApp
import com.fshake.mapboard.ui.design.DesignDemo
import com.fshake.mapboard.ui.theme.MapBoardTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * 唯一的 Activity：edge-to-edge + Compose 外壳。
 *
 * 不写 configChanges：旋转交给 ViewModel 与 rememberSaveable，地图对象由 ViewModel 持有。
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject
    lateinit var crashReportStore: CrashReportStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 设计演示只对 debug 包开放：用 `adb shell am start … --ez design_demo true` 打开，
        // 让“记录中/历史列表/卫星”这些状态不必先造一条真轨迹就能在地图上评审。
        //
        // 每次启动都**赋值**而不是只在为真时置真：进程还活着时再 `am start`（不带 extra）会复用
        // 同一个进程，上一轮的演示状态就会残留下来——表现为“点地图任意位置都弹轨迹气泡”。
        DesignDemo.enabled.value =
            BuildConfig.DEBUG && intent?.getBooleanExtra(DesignDemo.EXTRA_ENABLED, false) == true
        if (BuildConfig.DEBUG && !DesignDemo.enabled.value) {
            // 演示关闭时顺手清掉上次强杀留下的模拟 provider：它会被当成优先来源，
            // 让真实记录一颗点都收不到（详见 SimulatedTrackInjector.removeLeftoverProvider）
            com.fshake.mapboard.data.location.SimulatedTrackInjector.removeLeftoverProvider(this)
        }
        enableEdgeToEdge()
        setContent {
            MapBoardTheme {
                MapBoardApp(crashReportStore = crashReportStore)
            }
        }
    }
}
