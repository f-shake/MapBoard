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
import com.fshake.mapboard.shortcuts.AppShortcuts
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

    /**
     * “开始轨迹”的请求序号（桌面快捷方式）。
     *
     * 与 [openMapRequest] 同一套路：Activity 只记“请求了一次”，`MapScreen` 观察到变化后走
     * 与“开始记录”按钮完全相同的那道权限门禁。快捷方式带的是 action 而不是 extra，
     * 因为 action 能直接写在 `Intent(context, MainActivity::class.java)` 上，不依赖 extra 的键名。
     */
    private var startTrackRequest by mutableStateOf(0)

    /** “停止轨迹”的请求序号（桌面快捷方式，只在记录中才会出现）。 */
    private var stopTrackRequest by mutableStateOf(0)

    /** “继续上次”的请求序号（桌面快捷方式，只在有未结束会话时出现）。 */
    private var resumeTrackRequest by mutableStateOf(0)

    /** 打开诊断页的请求序号：设置页改成独立 Activity 之后，从那边点“诊断”走这里回地图页。 */
    private var openDiagnosticsRequest by mutableStateOf(0)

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
        // 冷启动就带着“打开地图”的 extra、或桌面快捷方式的 action 时，也要计入一次
        consumeActions(intent)
        // 旋转/进程重建后把三个快捷方式的请求序号恢复回来。
        // MapScreen 侧“已消费到的序号”用 rememberSaveable 保存，重建后同样会恢复；
        // 只恢复一边就会吞请求：request 归 0 而 handled 仍是 1，下一次请求 1 > 1 不成立。
        // 放在 consumeActions 之后：万一重建时 intent 里仍带着老 action，这里会把它覆盖回去，
        // 不会把同一动作执行两遍。
        savedInstanceState?.let { saved ->
            startTrackRequest = saved.getInt(STATE_START_TRACK_REQUEST, 0)
            stopTrackRequest = saved.getInt(STATE_STOP_TRACK_REQUEST, 0)
            resumeTrackRequest = saved.getInt(STATE_RESUME_TRACK_REQUEST, 0)
        }
        setContent {
            MapBoardTheme {
                MapBoardApp(
                    crashReportStore = crashReportStore,
                    onExitRequested = ::exitApp,
                    openMapRequest = openMapRequest,
                    startTrackRequest = startTrackRequest,
                    stopTrackRequest = stopTrackRequest,
                    resumeTrackRequest = resumeTrackRequest,
                    openDiagnosticsRequest = openDiagnosticsRequest,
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
        // 快捷方式里的“继续上次”只看数据库（未结束会话），不进 session 状态流：
        // 回一次前台复查一次，用户刚结束/删掉那条会话时快捷方式也就跟着消失
        uiScope.launch { AppShortcuts.refresh(this@MainActivity, trackRepository) }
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
        consumeActions(intent)
    }

    /**
     * 一次性请求：桌面快捷方式的 action 与“回到地图”的 extra 都在这里消费。
     *
     * 处理完立刻把 action/extra 摘掉：旋转重建会再走一次 onCreate 并重新读同一个 intent，
     * 不清掉就会把一次请求重放成两次（开始两次记录、或者刚关掉的页面又弹回来）。
     */
    private fun consumeActions(intent: Intent?) {
        if (intent == null) {
            return
        }
        when (intent.action) {
            ACTION_START_TRACK -> {
                startTrackRequest++
                // 顺手把页面拉回地图：用户可能正停在设置/诊断上，记录要看地图
                openMapRequest++
                intent.action = null
            }

            ACTION_STOP_TRACK -> {
                stopTrackRequest++
                openMapRequest++
                intent.action = null
            }

            ACTION_RESUME_TRACK -> {
                resumeTrackRequest++
                openMapRequest++
                intent.action = null
            }
        }
        if (intent.getBooleanExtra(TrackNotifications.EXTRA_OPEN_MAP, false)) {
            openMapRequest++
            intent.removeExtra(TrackNotifications.EXTRA_OPEN_MAP)
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_DIAGNOSTICS, false)) {
            openDiagnosticsRequest++
            intent.removeExtra(EXTRA_OPEN_DIAGNOSTICS)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // 与 MapScreen 的 handled 序号成对保存，理由见 onCreate
        outState.putInt(STATE_START_TRACK_REQUEST, startTrackRequest)
        outState.putInt(STATE_STOP_TRACK_REQUEST, stopTrackRequest)
        outState.putInt(STATE_RESUME_TRACK_REQUEST, resumeTrackRequest)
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

    companion object {
        private const val SERVICE_STOP_TIMEOUT_MILLIS = 5_000L
        private const val EXIT_GRACE_MILLIS = 300L

        /** 与 `MapScreen` 的 handled 序号成对保存的请求计数，见 `onSaveInstanceState`。 */
        private const val STATE_START_TRACK_REQUEST = "state_start_track_request"
        private const val STATE_STOP_TRACK_REQUEST = "state_stop_track_request"
        private const val STATE_RESUME_TRACK_REQUEST = "state_resume_track_request"

        /**
         * 桌面快捷方式“开始轨迹”的动作。
         *
         * 用 action 而不是 extra：`ShortcutInfoCompat` 的 intent 可以直接 `setAction`，
         * 不必维护一个 extra 键名；MainActivity 只认这三个动作，读到就清一次。
         */
        const val ACTION_START_TRACK = "com.fshake.mapboard.action.START_TRACK"

        /** 桌面快捷方式“停止轨迹”：只在记录中出现。 */
        const val ACTION_STOP_TRACK = "com.fshake.mapboard.action.STOP_TRACK"

        /** 桌面快捷方式“继续上次”：只在有未结束会话时出现。 */
        const val ACTION_RESUME_TRACK = "com.fshake.mapboard.action.RESUME_TRACK"

        /** 设置页（独立 Activity）里点“诊断”：把地图页拉回来并导航到诊断页。 */
        const val EXTRA_OPEN_DIAGNOSTICS = "com.fshake.mapboard.extra.OPEN_DIAGNOSTICS"

        /**
         * 回到地图页并打开诊断页。
         *
         * 必须带 `SINGLE_TOP`：不带时会把地图页重建成第二个实例，任务栈里留下两个地图页，
         * 返回键先回到旧实例、旧实例的“后台 1 分钟退出”计时也仍然挂着（第二个实例会按
         * Activity token 换一张地图，不一定崩，但不该存在）。
         * 带 `CLEAR_TOP` 是因为调用时设置页在地图页之上：先清掉它，再把地图页提到前面。
         */
        fun openDiagnosticsIntent(context: android.content.Context): Intent =
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_OPEN_DIAGNOSTICS, true)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
