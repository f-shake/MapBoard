package com.fshake.mapboard.logging

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 日志与崩溃文件统一的时间格式：本地时间，毫秒精度。
 *
 * 只依赖 java.time（minSdk 28 直接可用），纯 JVM 可单测。
 */
internal object LogTime {
    private val FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")

    /** 把瞬间格式化为本地时间文本。 */
    fun format(instant: Instant, zone: ZoneId = ZoneId.systemDefault()): String =
        FORMATTER.format(instant.atZone(zone))

    /** 当前时刻的本地时间文本。 */
    fun now(zone: ZoneId = ZoneId.systemDefault()): String = format(Instant.now(), zone)
}
