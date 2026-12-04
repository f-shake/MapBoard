package com.fshake.mapboard

import android.app.Application
import com.fshake.mapboard.data.AppFiles
import com.fshake.mapboard.logging.CrashReporter
import com.fshake.mapboard.logging.FileLogTree
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import timber.log.Timber

/**
 * 应用入口。
 *
 * 启动顺序（不要随意调换）：
 * 1. 建目录；
 * 2. debug 变体贴 DebugTree，任何变体都贴文件树；
 * 3. 安装未捕获异常处理器（先写文件再交给系统）；
 * 4. 记一条启动日志，包含版本与构建类型。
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

    override fun onCreate() {
        super.onCreate()

        appFiles.ensureDirectories()
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        }
        Timber.plant(fileLogTree)
        crashReporter.install()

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
    }
}
