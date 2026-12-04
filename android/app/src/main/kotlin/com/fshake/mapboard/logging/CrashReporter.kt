package com.fshake.mapboard.logging

import android.annotation.SuppressLint
import android.os.Build
import com.fshake.mapboard.BuildInfo

/**
 * 未捕获异常处理器。
 *
 * 崩溃发生时进程马上要死，所以必须先同步写崩溃文件、再委托系统默认处理器；
 * 写文件失败也不能阻断原崩溃流程（否则用户看到的是“卡住”而不是“闪退”）。
 */
class CrashReporter(
    private val logFiles: LogFiles,
    private val store: CrashReportStore,
    private val buildInfo: BuildInfo,
    private val deviceLabel: () -> String = { defaultDeviceLabel() },
) : Thread.UncaughtExceptionHandler {

    private var previous: Thread.UncaughtExceptionHandler? = null

    /** 安装到当前进程；重复调用不会把上一层处理器覆盖成自己。 */
    fun install() {
        previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler(this)
    }

    @SuppressLint("LogNotTimber")
    override fun uncaughtException(thread: Thread, throwable: Throwable) {
        try {
            val report = CrashReport.create(
                throwable = throwable,
                threadName = thread.name,
                buildInfo = buildInfo,
                device = deviceLabel(),
                logTail = logFiles.tailLines(CrashReport.LOG_TAIL_LINES),
            )
            store.write(report)
        } catch (e: Exception) {
            // 崩溃路径上不再抛：写不进去就算了，下次启动没有提示是预期行为。
            // 这里不能用 Timber（可能走到文件树，形成二次失败），只写 logcat。
            android.util.Log.e("MapBoard", "写崩溃文件失败", e)
        }
        val handler = previous
        if (handler != null && handler !== this) {
            handler.uncaughtException(thread, throwable)
        }
    }

    private companion object {
        fun defaultDeviceLabel(): String =
            "${Build.MANUFACTURER} ${Build.MODEL} / Android ${Build.VERSION.RELEASE}" +
                " (API ${Build.VERSION.SDK_INT})"
    }
}
