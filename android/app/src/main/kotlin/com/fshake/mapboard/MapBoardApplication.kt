package com.fshake.mapboard

import android.app.Application
import com.arcgismaps.ArcGISEnvironment
import com.fshake.mapboard.data.AppFiles
import com.fshake.mapboard.debughook.DebugTrackHooks
import com.fshake.mapboard.domain.repo.TrackRepository
import com.fshake.mapboard.logging.CrashReporter
import com.fshake.mapboard.logging.FileLogTree
import com.fshake.mapboard.shortcuts.AppShortcuts
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * 应用入口。
 *
 * 启动顺序（不要随意调换）：
 * 1. 给 Esri 运行时设 application context（任何地图对象都要求它先就位）；
 * 2. 建目录；
 * 3. debug 变体贴 DebugTree，任何变体都贴文件树；
 * 4. 安装未捕获异常处理器（先写文件再交给系统）；
 * 5. 记一条启动日志，包含版本与构建类型。
 */
@HiltAndroidApp
class MapBoardApplication : Application() {
    @Inject
    lateinit var appFiles: AppFiles

    @Inject
    lateinit var buildInfo: BuildInfo

    @Inject
    lateinit var fileLogTree: FileLogTree

    @Inject
    lateinit var crashReporter: CrashReporter

    @Inject
    lateinit var trackRepository: TrackRepository

    /** 与进程同生命周期：目前只用来跟随记录状态刷新桌面快捷方式。 */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()

        // 必须早于任何 Esri 对象；失败不阻断启动（地图会报错，日志里有原因）
        try {
            ArcGISEnvironment.applicationContext = this
        } catch (e: RuntimeException) {
            Timber.e(e, "Esri 运行时初始化失败")
        }

        appFiles.ensureDirectories()
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        }
        Timber.plant(fileLogTree)
        crashReporter.install()

        // 桌面快捷方式（长按图标）：随记录状态增删。StateFlow 会立刻发一次当前值，
        // 所以进程启动时这里就顺手注册了“开始轨迹”（以及此刻该有的停止/继续）
        appScope.launch {
            trackRepository.session.collect {
                AppShortcuts.refresh(this@MapBoardApplication, trackRepository)
            }
        }

        Timber.i(
            "启动：version=%s code=%d debug=%s package=%s",
            buildInfo.versionName,
            buildInfo.versionCode,
            buildInfo.isDebug,
            buildInfo.applicationId,
        )
        // 文件日志首次写入失败时 FileLogTree 会自我停用；这里补一条 logcat，
        // 因为此时文件树已经不能再记录“自己不可用”。
        if (fileLogTree.isDisabled) {
            Timber.w("文件日志不可用（logs 目录不可写），本次运行只输出到 logcat")
        }

        // 调试用：远端模拟器没法用 `adb emu geo fix`（客户端直连本机 5554），
        // 只能由应用自己开 test provider 造轨迹。注入器整份在 src/debug，release 里没有。
        if (BuildConfig.DEBUG && DebugTrackHooks.startIfRequested(this)) {
            Timber.i("模拟轨迹注入已在启动阶段拉起")
        }
    }
}
