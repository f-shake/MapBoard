package com.fshake.mapboard.logging

import com.fshake.mapboard.data.AppFiles
import java.io.File
import java.io.IOException

/**
 * 崩溃文件的存放与“待提示/已提示”状态。
 *
 * pending 文件只会被消费一次：读成功后立刻改名为 .shown，所以旋转或二次启动都不会重复弹。
 * 解析失败的文件改名为 .corrupt，避免每次启动都重试。
 * 不依赖 Android，纯 JVM 可单测。
 */
class CrashReportStore(val directory: File) {
    /** 待提示的崩溃报告。 */
    val pendingFile: File = File(directory, AppFiles.CRASH_FILE_NAME)

    /** 已提示过的副本，保留供排查。 */
    val shownFile: File = File(directory, AppFiles.SHOWN_CRASH_FILE_NAME)

    private val corruptFile: File = File(directory, AppFiles.CORRUPT_CRASH_FILE_NAME)

    /** 是否有待提示的崩溃。 */
    fun hasPending(): Boolean = pendingFile.isFile

    /**
     * 写一份新的崩溃报告，只保留最新一份。
     *
     * 崩溃路径上不能抛异常：失败返回 false，由调用方决定是否记日志。
     */
    @Synchronized
    fun write(report: CrashReport): Boolean {
        return try {
            if (!directory.isDirectory && !directory.mkdirs()) {
                return false
            }
            val temp = File(directory, AppFiles.CRASH_FILE_NAME + ".tmp")
            temp.writeText(report.format(), Charsets.UTF_8)
            if (pendingFile.exists() && !pendingFile.delete()) {
                return false
            }
            temp.renameTo(pendingFile)
        } catch (e: IOException) {
            false
        }
    }

    /**
     * 取出待提示的崩溃并改名为已提示。
     *
     * 没有文件、读不出来、解析失败都返回 null；解析失败的文件改名为 .corrupt 后不再重试。
     */
    @Synchronized
    fun takePending(): CrashReport? {
        if (!pendingFile.isFile) {
            return null
        }
        val text = try {
            pendingFile.readText(Charsets.UTF_8)
        } catch (e: IOException) {
            return null
        }
        val report = CrashReport.parse(text)
        if (report == null) {
            corruptFile.delete()
            pendingFile.renameTo(corruptFile)
            return null
        }
        shownFile.delete()
        pendingFile.renameTo(shownFile)
        return report
    }

    /** 最近一次已提示过的崩溃；没有或解析失败返回 null（诊断页显示“无”）。 */
    fun lastShown(): CrashReport? {
        if (!shownFile.isFile) {
            return null
        }
        return try {
            CrashReport.parse(shownFile.readText(Charsets.UTF_8))
        } catch (e: IOException) {
            null
        }
    }
}
