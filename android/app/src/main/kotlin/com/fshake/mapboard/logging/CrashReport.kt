package com.fshake.mapboard.logging

import com.fshake.mapboard.BuildInfo

/**
 * 崩溃报告：内存模型、文本格式与解析。
 *
 * 文件格式（纯文本）：
 * ```
 * time=...
 * version=...
 * versionCode=...
 * package=...
 * device=...
 * thread=...
 * exception=...
 * message=...
 * firstFrame=...
 * stack:
 * <堆栈>
 * -- log tail (last 50 lines) --
 * <日志尾巴>
 * ```
 * 不依赖 Android：设备信息由调用方传入，因此纯 JVM 可单测。
 */
data class CrashReport(
    val time: String,
    val versionName: String,
    val versionCode: Int,
    val applicationId: String,
    val device: String,
    val thread: String,
    val exceptionType: String,
    val message: String,
    val firstFrame: String,
    val stackTrace: String,
    val logTail: List<String>,
) {
    /**
     * 生成文件文本。
     *
     * 总长度超过 [maxBytes] 时截断堆栈并追加 [TRUNCATED_MARK]；头部的关键字段与日志尾巴不截断，
     * 崩溃排查最需要的是“哪个版本、什么异常、最后几行日志”。
     */
    fun format(maxBytes: Int = MAX_BYTES): String {
        // message 可能很长（甚至几 MB），先单独截断，保证 header 有界；否则尾巴/堆栈预算会被挤成 0
        val clippedMessage = truncateToBytes(message, MAX_MESSAGE_BYTES)
        val header = buildString {
            append("time=").append(time).append('\n')
            append("version=").append(versionName).append('\n')
            append("versionCode=").append(versionCode).append('\n')
            append("package=").append(applicationId).append('\n')
            append("device=").append(device).append('\n')
            append("thread=").append(thread).append('\n')
            append("exception=").append(exceptionType).append('\n')
            append("message=").append(clippedMessage.replace('\n', ' ')).append('\n')
            append("firstFrame=").append(firstFrame).append('\n')
            append(STACK_MARKER).append('\n')
        }
        val tailMarkerLine = LOG_TAIL_MARKER + "\n"
        val rawTail = logTail.joinToString("\n", postfix = "\n")
        // 头部、截断标记、尾巴标题行是固定开销；剩余预算先给尾巴、再给堆栈。
        // 只截堆栈不够：50 行日志本身就可能超过 64 KiB（复核第 1 轮问题 3）。
        val fixedBytes = header.toByteArray(Charsets.UTF_8).size +
            TRUNCATED_MARK.length + 2 +
            tailMarkerLine.toByteArray(Charsets.UTF_8).size
        var truncated = clippedMessage.length < message.length
        var tail = rawTail
        val tailBudget = (maxBytes - fixedBytes).coerceAtLeast(0)
        if (tail.toByteArray(Charsets.UTF_8).size > tailBudget) {
            tail = truncateTailToBytes(tail, tailBudget)
            truncated = true
        }
        val stackBudget = (maxBytes - fixedBytes - tail.toByteArray(Charsets.UTF_8).size).coerceAtLeast(0)
        val stack = truncateToBytes(stackTrace, stackBudget)
        if (stack.length < stackTrace.length) {
            truncated = true
        }
        return buildString {
            append(header)
            append(stack)
            if (truncated) {
                append('\n').append(TRUNCATED_MARK)
            }
            append('\n')
            append(tailMarkerLine)
            append(tail)
        }
    }

    companion object {
        /** 崩溃文件上限：64 KiB。 */
        const val MAX_BYTES: Int = 64 * 1024

        /** message 字段单独的上限：防止一条超长异常消息把整个文件撑爆。 */
        const val MAX_MESSAGE_BYTES: Int = 4 * 1024

        /** 堆栈被截断时的标记。 */
        const val TRUNCATED_MARK: String = "[truncated]"

        /** 没有业务帧时的占位文案。 */
        const val NO_BUSINESS_FRAME: String = "（无业务帧）"

        /** 日志尾巴取多少行。 */
        const val LOG_TAIL_LINES: Int = 50

        private const val STACK_MARKER = "stack:"
        private const val LOG_TAIL_MARKER = "-- log tail (last 50 lines) --"
        private const val BUSINESS_PACKAGE_PREFIX = "com.fshake.mapboard."

        /**
         * 由未捕获异常构造报告。
         *
         * [time] 与 [device] 由调用方给，便于 Compose 侧与测试注入。
         */
        fun create(
            throwable: Throwable,
            threadName: String,
            buildInfo: BuildInfo,
            device: String,
            logTail: List<String>,
            time: String = LogTime.now(),
        ): CrashReport = CrashReport(
            time = time,
            versionName = buildInfo.versionName,
            versionCode = buildInfo.versionCode,
            applicationId = buildInfo.applicationId,
            device = device,
            thread = threadName,
            exceptionType = throwable.javaClass.name,
            message = throwable.message.orEmpty(),
            firstFrame = firstBusinessFrame(throwable),
            stackTrace = throwable.stackTraceToString(),
            logTail = logTail,
        )

        /**
         * 取第一条业务帧：跳过 java/kotlin/android/androidx/com.android 这些框架帧。
         *
         * 只看 `com.fshake.mapboard.` 前缀的帧；没有就返回 [NO_BUSINESS_FRAME]。
         */
        fun firstBusinessFrame(throwable: Throwable): String =
            throwable.stackTrace
                .firstOrNull { it.className.startsWith(BUSINESS_PACKAGE_PREFIX) }
                ?.toString()
                ?: NO_BUSINESS_FRAME

        /**
         * 解析文件文本；缺关键字段或格式不对返回 null（调用方按“损坏”处理，不弹窗）。
         */
        fun parse(text: String): CrashReport? {
            val normalized = text.replace("\r\n", "\n")
            val stackIndex = normalized.indexOf(STACK_MARKER + "\n")
            if (stackIndex < 0) {
                return null
            }
            val headerText = normalized.substring(0, stackIndex)
            val rest = normalized.substring(stackIndex + STACK_MARKER.length + 1)
            val tailIndex = rest.indexOf(LOG_TAIL_MARKER)
            val stackTrace = if (tailIndex >= 0) {
                rest.substring(0, tailIndex).trimEnd('\n')
            } else {
                rest.trimEnd('\n')
            }
            val logTail = if (tailIndex >= 0) {
                rest.substring(tailIndex + LOG_TAIL_MARKER.length)
                    .trimStart('\n')
                    .split('\n')
                    .filter { it.isNotEmpty() }
            } else {
                emptyList()
            }
            val fields = headerText.split('\n').mapNotNull { line ->
                val separator = line.indexOf('=')
                if (separator <= 0) {
                    null
                } else {
                    line.substring(0, separator) to line.substring(separator + 1)
                }
            }.toMap()
            return CrashReport(
                time = fields["time"] ?: return null,
                versionName = fields["version"] ?: return null,
                versionCode = fields["versionCode"]?.toIntOrNull() ?: return null,
                applicationId = fields["package"] ?: return null,
                device = fields["device"].orEmpty(),
                thread = fields["thread"].orEmpty(),
                exceptionType = fields["exception"] ?: return null,
                message = fields["message"].orEmpty(),
                firstFrame = fields["firstFrame"].orEmpty(),
                stackTrace = stackTrace,
                logTail = logTail,
            )
        }

        /**
         * 按 UTF-8 字节数截断；不切断多字节字符。
         */
        private fun truncateToBytes(text: String, maxBytes: Int): String {
            if (maxBytes <= 0) {
                return ""
            }
            if (text.toByteArray(Charsets.UTF_8).size <= maxBytes) {
                return text
            }
            var end = minOf(text.length, maxBytes)
            while (end > 0 && text.substring(0, end).toByteArray(Charsets.UTF_8).size > maxBytes) {
                end--
            }
            return text.substring(0, end)
        }

        /**
         * 从尾部保留 [maxBytes] 字节，并丢掉被截断的第一行。
         *
         * 日志尾巴要保留“最后几行”，所以从后往前留；起点落在多字节字符中间时往后挪到边界。
         */
        private fun truncateTailToBytes(text: String, maxBytes: Int): String {
            if (maxBytes <= 0) {
                return ""
            }
            val bytes = text.toByteArray(Charsets.UTF_8)
            if (bytes.size <= maxBytes) {
                return text
            }
            var start = bytes.size - maxBytes
            while (start < bytes.size && (bytes[start].toInt() and 0xC0) == 0x80) {
                start++
            }
            val slice = String(bytes, start, bytes.size - start, Charsets.UTF_8)
            val firstNewline = slice.indexOf('\n')
            return if (firstNewline >= 0) slice.substring(firstNewline + 1) else ""
        }
    }
}
