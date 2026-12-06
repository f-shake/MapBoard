package com.fshake.mapboard

import android.content.Intent
import android.os.Bundle
import android.os.Process
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.fshake.mapboard.data.ftpserver.FtpServerRepositoryImpl
import com.fshake.mapboard.domain.model.FtpServerState
import com.fshake.mapboard.domain.model.MapSettings
import com.fshake.mapboard.domain.model.TrackSessionState
import com.fshake.mapboard.domain.repo.TrackRepository
import com.fshake.mapboard.logging.CrashReportStore
import com.fshake.mapboard.service.TrackNotifications
import com.fshake.mapboard.ui.MapBoardApp
import com.fshake.mapboard.ui.design.DesignDemo
import com.fshake.mapboard.ui.theme.MapBoardTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/**
 * 唯一的 Activity：edge-to-edge + Compose 外壳。
 *
 * 不写 configChanges：旋转交给 ViewModel 与 rememberSaveable，地图对象由 ViewModel 持有。
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject
    lateinit var crashReportStore: CrashReportStore

    /** 双击返回退出时要先停掉的前台服务，否则进程没了服务记录还在。 */
    @Inject
    lateinit var ftpRepository: FtpServerRepositoryImpl

    @Inject
    lateinit var trackRepository: TrackRepository

    @Inject
    lateinit var settingsRepository: com.fshake.mapboard.domain.repo.SettingsRepository

    /** 后台退出倒计时的句柄：回到前台就取消，别让“回来之后又被退出”。 */
    private var backgroundExitJob: Job? = null

    /** 与 Activity 同生命周期的轻活（读设置、计时）。 */
    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /**
     * “回到地图页”的请求序号。
     *
     * 点轨迹通知时要回到地图页（用户可能正停在设置或属性表）。导航控制器在 Compose 里，
     * Activity 只能把“请求了一次”这件事记下来，由 `MapBoardApp` 观察到变化后回退栈。
     * 冷启动时栈本来就停在地图页，这个请求是空操作。
     */
    private var openMapRequest by mutableStateOf(0)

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
            // 让真实记录一颗点都收不到（详见 DebugTrackHooks 与 debug 源集里的注入器）
            com.fshake.mapboard.debughook.DebugTrackHooks.removeLeftoverProvider(this)
        }

        enableEdgeToEdge()
        // 冷启动就带着“打开地图”的通知 extra 时也要计入一次。
        // 处理完立刻摘掉 extra：否则旋转屏幕重新 onCreate 会再读一次，
        // 用户从地图进设置后被弹回地图（一次性请求被重放）
        if (intent?.getBooleanExtra(TrackNotifications.EXTRA_OPEN_MAP, false) == true) {
            openMapRequest++
            intent?.removeExtra(TrackNotifications.EXTRA_OPEN_MAP)
        }
        setContent {
            MapBoardTheme {
                MapBoardApp(
                    crashReportStore = crashReportStore,
                    onExitRequested = ::exitApp,
                    openMapRequest = openMapRequest,
                )
            }
        }
        // 屏幕常亮：设置里改一下就立刻生效，不必退出重进（D8）。
        // 用窗口标志而不是 Wakelock：它随窗口的前台/后台自动失效，不会忘了释放。
        uiScope.launch {
            settingsRepository.settings.collect { settings ->
                window.decorView.keepScreenOn = settings.keepScreenOn
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // 回到前台：上一次的“后台满 1 分钟退出”作废
        backgroundExitJob?.cancel()
        backgroundExitJob = null
    }

    override fun onStop() {
        super.onStop()
        scheduleBackgroundExit()
    }

    /**
     * 旋转/重建会换一个 Activity 实例，旧实例必须把自己的协程收掉。
     *
     * 不收的后果：旧实例在 `onStop` 起的 60 秒计时器照旧跑，到点就 `finishAndRemoveTask` +
     * 杀进程——用户正用着新实例，应用却自己没了。设置收集器也会跟着漏一个。
     */
    override fun onDestroy() {
        uiScope.cancel()
        super.onDestroy()
    }

    /**
     * 进入后台满 [MapSettings.BACKGROUND_EXIT_SECONDS] 秒后退出应用。
     *
     * 两道豁免：**正在记录轨迹**（用户明确要它在后台记下去）与 **FTP 服务开着**
     * （用户正从电脑传文件进来）。这两件事都不该被“省电”掐断，所以到点也不退。
     */
    private fun scheduleBackgroundExit() {
        val settings = settingsRepository.settings.value
        if (!settings.exitWhenBackgrounded) {
            return
        }
        if (isBusyInBackground()) {
            Timber.i("后台退出：记录或 FTP 仍在跑，跳过")
            return
        }
        backgroundExitJob?.cancel()
        backgroundExitJob = uiScope.launch {
            delay(MapSettings.BACKGROUND_EXIT_SECONDS * 1_000L)
            if (isBusyInBackground()) {
                Timber.i("后台退出：倒计时结束时记录或 FTP 仍在跑，跳过")
                return@launch
            }
            Timber.i("后台退出：已在后台 %d 秒", MapSettings.BACKGROUND_EXIT_SECONDS)
            exitApp()
        }
    }

    /** 后台里不该被打断的活：轨迹记录与 FTP。 */
    private fun isBusyInBackground(): Boolean {
        val session = trackRepository.session.value
        if (session is TrackSessionState.Recording || session == TrackSessionState.Stopping) {
            return true
        }
        return ftpRepository.state.value != FtpServerState.Stopped
    }

    /**
     * 点轨迹通知（应用已在后台）时走这里。
     *
     * 必须 `setIntent` 后再处理：否则下一次 `getIntent()` 还是旧的，冷启动判断会错。
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(TrackNotifications.EXTRA_OPEN_MAP, false)) {
            openMapRequest++
            intent.removeExtra(TrackNotifications.EXTRA_OPEN_MAP)
        }
    }

    /**
     * 真正退出：先停前台服务，再收任务栈与进程。
     *
     * 只 `finish()` 会留下“进程活着、Activity 没了”的状态（MAUI 版线上因此出过
     * `window already associated with an active Activity`）；用户要的也是“按两下就真退出”，
     * 不是回到桌面后一直驻留。
     *
     * 收尾用独立作用域：`finishAndRemoveTask()` 会销毁 Activity，`lifecycleScope` 随之取消，
     * 尾部的 `killProcess` 就跑不到了。
     */
    private fun exitApp() {
        Timber.i("退出应用：开始收尾")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope.launch {
            // 两个服务各自计时：FTP 停得慢不能吃掉轨迹的收尾预算（轨迹要落盘最后一段）
            withTimeoutOrNull(SERVICE_STOP_TIMEOUT_MILLIS) {
                stopQuietly { ftpRepository.stop() }
            }
            withTimeoutOrNull(SERVICE_STOP_TIMEOUT_MILLIS) {
                stopQuietly { trackRepository.stop() }
            }
            Timber.i("退出应用：服务已收尾，收任务栈")
            finishAndRemoveTask()
            // 留一点时间让任务栈移除与 onDestroy 回调跑完，再收进程
            delay(EXIT_GRACE_MILLIS)
            Timber.i("退出应用：杀进程")
            Process.killProcess(Process.myPid())
        }
    }

    /**
     * 停服务时只吞业务异常。
     *
     * 取消（包括 `withTimeoutOrNull` 注入的 `TimeoutCancellationException`）必须往外抛，
     * 否则超时会被当成“停成功了”，后面的服务收尾被跳过。
     */
    private suspend fun stopQuietly(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "停止服务失败")
        }
    }

    private companion object {
        const val SERVICE_STOP_TIMEOUT_MILLIS = 5_000L
        const val EXIT_GRACE_MILLIS = 300L
    }
}
