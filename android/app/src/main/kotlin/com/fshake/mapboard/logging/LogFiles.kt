package com.fshake.mapboard.logging

import com.fshake.mapboard.data.AppFiles
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * 日志文件的路径、轮转与读取。
 *
 * 约定：单文件上限 2 MiB，保留 mapboard.log / mapboard.log.1 / mapboard.log.2 三份；
 * 每条日志立即落盘（A1 数据量小，先保证正确）。
 * 不依赖 Android，纯 JVM 可直接单测。
 */
class LogFiles(val directory: File) {
    /** 当前日志文件。 */
    val logFile: File = File(directory, AppFiles.LOG_FILE_NAME)

    /** 轮转文件路径：0 是当前文件，1 起是历史文件。 */
    fun rotatedFile(index: Int): File =
        if (index <= 0) logFile else File(directory, AppFiles.LOG_FILE_NAME + "." + index)

    /** 已存在的日志文件，新的在前。 */
    fun allFiles(): List<File> =
        (0 until DEFAULT_KEEP_FILES).map(::rotatedFile).filter { it.isFile }

    /** 日志占用的字节数。 */
    fun totalSize(): Long = allFiles().sumOf { it.length() }

    /**
     * 追加一行。
     *
     * 先判断是否需要轮转，再以追加方式写入并立刻关闭。返回 false 表示写失败，
     * 调用方应停用文件日志而不是重试（例如磁盘满、目录被同名文件占住）。
     */
    @Synchronized
    fun append(
        line: String,
        maxBytes: Long = DEFAULT_MAX_BYTES,
        keepFiles: Int = DEFAULT_KEEP_FILES,
    ): Boolean {
        return try {
            if (!directory.isDirectory && !directory.mkdirs()) {
                return false
            }
            val bytes = line.toByteArray(Charsets.UTF_8)
            if (logFile.length() + bytes.size > maxBytes) {
                if (!rotate(keepFiles)) {
                    // 轮转失败不丢日志：继续写当前文件，并留个标记让 FileLogTree 补一条警告
                    rotationFailed = true
                }
            }
            logFile.appendBytes(bytes)
            true
        } catch (e: IOException) {
            false
        }
    }

    /**
     * 追加一行，但不做轮转检查。
     *
     * 只给“轮转失败”的警告行用：警告本身不能再触发轮转，否则失败标志会被反复重置。
     */
    @Synchronized
    fun appendNoRotate(line: String): Boolean {
        return try {
            if (!directory.isDirectory && !directory.mkdirs()) {
                return false
            }
            logFile.appendBytes(line.toByteArray(Charsets.UTF_8))
            true
        } catch (e: IOException) {
            false
        }
    }

    /**
     * 取走并清除“上次轮转失败”标记。
     *
     * 轮转失败时当前文件仍可写，所以不走 [append] 的失败分支；由调用方补一行警告。
     */
    @Synchronized
    fun consumeRotationFailure(): Boolean {
        val failed = rotationFailed
        rotationFailed = false
        return failed
    }

    /**
     * 读取末尾若干行，最多读 64 KiB。
     *
     * 从文件中间开始读时第一条可能是半行，直接丢弃，避免把半行当成完整日志。
     */
    fun tailLines(lineCount: Int, maxBytes: Int = DEFAULT_TAIL_BYTES): List<String> {
        if (lineCount <= 0 || !logFile.isFile) {
            return emptyList()
        }
        return try {
            val length = logFile.length()
            val start = (length - maxBytes.toLong()).coerceAtLeast(0L)
            val bytes = ByteArray((length - start).toInt())
            RandomAccessFile(logFile, "r").use { file ->
                file.seek(start)
                file.readFully(bytes)
            }
            val lines = String(bytes, Charsets.UTF_8).split('\n')
            val visible = if (start > 0L) lines.drop(1) else lines
            visible
                .map { it.trimEnd('\r') }
                .filter { it.isNotEmpty() }
                .takeLast(lineCount)
        } catch (e: IOException) {
            emptyList()
        }
    }

    /** 删除全部日志文件，返回实际删除的数量；删不掉的跳过（文件被占用时）。 */
    @Synchronized
    fun clear(): Int = allFiles().count { it.delete() }

    /** 日志目录是否可写；诊断页据此显示“日志不可写”。 */
    fun isWritable(): Boolean = directory.isDirectory && directory.canWrite()

    /**
     * 轮转：删最旧一份，历史文件依次后移，当前文件变成 .1。
     *
     * 返回 false 表示改名/删除失败（例如文件被占用）；调用方继续写原文件，等下次再试。
     */
    private fun rotate(keepFiles: Int): Boolean {
        return try {
            if (keepFiles <= 1) {
                return logFile.delete()
            }
            File(directory, AppFiles.LOG_FILE_NAME + "." + (keepFiles - 1)).delete()
            var allMoved = true
            for (index in keepFiles - 2 downTo 1) {
                val from = File(directory, AppFiles.LOG_FILE_NAME + "." + index)
                if (!from.isFile) {
                    // 首次轮转时 .1/.2 还不存在，跳过不算失败
                    continue
                }
                val to = File(directory, AppFiles.LOG_FILE_NAME + "." + (index + 1))
                if (!from.renameTo(to)) {
                    allMoved = false
                }
            }
            logFile.renameTo(File(directory, AppFiles.LOG_FILE_NAME + ".1")) && allMoved
        } catch (e: IOException) {
            false
        }
    }

    /** 上次轮转是否失败；由 [consumeRotationFailure] 取走。 */
    @Volatile
    private var rotationFailed: Boolean = false

    companion object {
        /** 单个日志文件上限：2 MiB。 */
        const val DEFAULT_MAX_BYTES: Long = 2L * 1024 * 1024

        /** 保留的文件数：当前文件 + 2 个历史文件。 */
        const val DEFAULT_KEEP_FILES: Int = 3

        /** 读日志尾巴时的最大读取量：64 KiB。 */
        const val DEFAULT_TAIL_BYTES: Int = 64 * 1024
    }
}
