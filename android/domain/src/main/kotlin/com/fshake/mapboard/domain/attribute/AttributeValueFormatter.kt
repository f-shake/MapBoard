package com.fshake.mapboard.domain.attribute

import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 把要素属性值格式化成单元格文本。
 *
 * Esri Kotlin SDK 给的时间值是 `java.time.*`（不是 `java.util.Date`），
 * 所以这里按 `Instant`/`LocalDate`/`LocalTime`/`OffsetDateTime` 分支处理；
 * 时间统一按设备时区显示，与桌面端观感一致。
 */
object AttributeValueFormatter {

    private val DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val TIME = DateTimeFormatter.ofPattern("HH:mm:ss")

    fun format(value: Any?): String = when (value) {
        null -> ""
        is String -> value
        is Boolean -> if (value) "是" else "否"
        is Int, is Long, is Short, is Byte -> value.toString()
        is Double -> number(value)
        is Float -> number(value.toDouble())
        is BigDecimal -> value.stripTrailingZeros().toPlainString()
        is Instant -> DATE_TIME.format(value.atZone(ZoneId.systemDefault()))
        is OffsetDateTime -> DATE_TIME.format(value.atZoneSameInstant(ZoneId.systemDefault()))
        is LocalDate -> DATE.format(value)
        is LocalTime -> TIME.format(value)
        else -> value.toString()
    }

    /** 去掉了 `.0` 尾巴的数值文本；`1.5` 仍是 `1.5`，大数不会变成科学计数法。 */
    fun number(value: Double): String {
        if (!value.isFinite()) {
            return value.toString()
        }
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
    }
}
