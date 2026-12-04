package com.fshake.mapboard.logging

import java.time.Instant
import java.time.ZoneId
import timber.log.Timber

/**
 * 把 Timber 日志写进 [LogFiles] 的树。
 *
 * 只写 INFO 及以上；写失败时停用自身（置 [isDisabled]）而不是抛异常或递归写日志，
 * 诊断页据此显示“日志不可写”。不依赖 Android 的 Log 常量与格式化，
 * 纯 JVM 可直接单测（时间与目录都可注入）。
 */
class FileLogTree(
    private val logFiles: LogFiles,
    private val maxBytes: Long = LogFiles.DEFAULT_MAX_BYTES,
    private val keepFiles: Int = LogFiles.DEFAULT_KEEP_FILES,
    private val now: () -> Instant = Instant::now,
    private val zone: ZoneId = ZoneId.systemDefault(),
) : Timber.Tree() {
    /** 是否已因写失败而停止写文件。 */
    @Volatile
    var isDisabled: Boolean = false
        private set

    /** 本轮轮转失败是否已经补过警告；成功轮转后复位，避免每条日志都刷一条。 */
    private var rotationWarningShown: Boolean = false

    override fun isLoggable(tag: String?, priority: Int): Boolean =
        !isDisabled && priority >= PRIORITY_INFO

    override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
        if (isDisabled) {
            return
        }
        val line = buildString {
            append(LogTime.format(now(), zone))
            append(' ')
            append(priorityLetter(priority))
            append('/')
            append(tag ?: DEFAULT_TAG)
            append(": ")
            append(message)
            if (t != null) {
                append('\n')
                append(t.stackTraceToString())
            }
            append('\n')
        }
        if (!logFiles.append(line, maxBytes, keepFiles)) {
            isDisabled = true
            return
        }
        if (logFiles.consumeRotationFailure()) {
            // 轮转失败但当前文件仍可写：同一轮失败只补一条警告，别每条日志都刷。
            // 必须走 appendNoRotate，否则这条警告自己又会触发轮转、把失败标志重新置上。
            if (!rotationWarningShown) {
                rotationWarningShown = logFiles.appendNoRotate(
                    LogTime.format(now(), zone) + " W/" + (tag ?: DEFAULT_TAG) +
                        ": 日志轮转失败，继续写入当前文件\n",
                )
            }
        } else {
            rotationWarningShown = false
        }
    }

    private fun priorityLetter(priority: Int): Char = when (priority) {
        PRIORITY_VERBOSE -> 'V'
        PRIORITY_DEBUG -> 'D'
        PRIORITY_INFO -> 'I'
        PRIORITY_WARN -> 'W'
        PRIORITY_ERROR -> 'E'
        PRIORITY_ASSERT -> 'A'
        else -> 'I'
    }

    private companion object {
        const val DEFAULT_TAG = "MapBoard"

        // 与 android.util.Log 的数值一致；这里不引 Android 类型，保证纯 JVM 单测可用。
        const val PRIORITY_VERBOSE = 2
        const val PRIORITY_DEBUG = 3
        const val PRIORITY_INFO = 4
        const val PRIORITY_WARN = 5
        const val PRIORITY_ERROR = 6
        const val PRIORITY_ASSERT = 7
    }
}
