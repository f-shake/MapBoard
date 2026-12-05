package com.fshake.mapboard.data

import android.content.Context
import java.io.File

/**
 * 应用私有目录策略。
 *
 * 只负责描述路径与建目录，不在这里做任何读写：日志、崩溃、偏好与调试数据各有专门的使用方，
 * A2 起的仓储也从这里取目录，不再各自拼 filesDir。
 *
 * 主构造器接收 filesDir，纯 JVM 单测可以直接给临时目录；Android 侧用 Context 构造。
 */
class AppFiles(val filesDir: File, val cacheDir: File = File(filesDir, "cache")) {
    constructor(context: Context) : this(context.filesDir, context.cacheDir)

    /** 运行日志：mapboard.log 与轮转出来的历史文件。 */
    val logs: File = File(filesDir, "logs")

    /** 崩溃报告：last-crash.txt 与已提示副本。 */
    val crash: File = File(filesDir, "crash")

    /** 工程与图层数据，A2 起使用。 */
    val data: File = File(filesDir, "data")

    /** 偏好与设置，A2 起使用。 */
    val prefs: File = File(filesDir, "prefs")

    /**
     * 收件箱：FTP 服务的根目录（A3 起）。
     *
     * 刻意与 data/prefs 分开：匿名 FTP 用户只能在这里读写，碰不到工程配置与偏好。
     */
    val inbox: File = File(filesDir, "inbox")

    /**
     * 轨迹库与导出的 GPX（A4 起）。
     *
     * 库文件（tracks.db）与 GPX 同目录：一次 `run-as` 就能把两者一起拷出来对账
     * （“界面说有 N 个点 / 文件里也是 N 个点”这种排查只靠库或只靠文件都做不了），
     * 用户要备份时也是整目录一起导。
     */
    val tracks: File = File(filesDir, "tracks")

    /** 需要预先建好的全部目录，顺序固定，便于诊断页按固定顺序展示。 */
    val directories: List<File> = listOf(logs, crash, data, prefs, inbox, tracks)

    /**
     * 建立全部子目录。
     *
     * 幂等：已存在的目录不会被重复创建；返回是否全部就位，失败由调用方决定如何提示。
     */
    fun ensureDirectories(): Boolean {
        directories.forEach { it.mkdirs() }
        return directories.all { it.isDirectory }
    }

    companion object {
        /** 当前日志文件名；轮转文件在它后面追加 .1 / .2。 */
        const val LOG_FILE_NAME = "mapboard.log"

        /** 待提示的崩溃报告文件名。 */
        const val CRASH_FILE_NAME = "last-crash.txt"

        /** 已提示过的崩溃报告副本，保留供排查。 */
        const val SHOWN_CRASH_FILE_NAME = "last-crash.shown.txt"

        /** 解析失败的崩溃报告，改名后不再重试。 */
        const val CORRUPT_CRASH_FILE_NAME = "last-crash.corrupt.txt"
    }
}
