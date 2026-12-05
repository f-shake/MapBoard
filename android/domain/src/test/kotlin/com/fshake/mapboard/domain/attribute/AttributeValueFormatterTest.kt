package com.fshake.mapboard.domain.attribute

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.TimeZone
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * 属性值格式化：Esri 给的 `java.time.*`、数值去零、布尔中文化。
 *
 * 时区相关的用例固定成 +08:00 再断言具体文本——断言“长度是 19”对任何时区、任何时刻都成立，
 * 把时区换算改坏（例如漏掉 `atZoneSameInstant`）也照样绿，等于没测。
 */
class AttributeValueFormatterTest {

    private lateinit var originalZone: TimeZone

    @BeforeEach
    fun fixDeviceZone() {
        originalZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"))
    }

    @AfterEach
    fun restoreDeviceZone() {
        TimeZone.setDefault(originalZone)
    }

    @Test
    fun nullBecomesEmptyString() {
        assertEquals("", AttributeValueFormatter.format(null))
    }

    @Test
    fun numbersDropTrailingZeros() {
        assertEquals("12", AttributeValueFormatter.format(12.0))
        assertEquals("12.5", AttributeValueFormatter.format(12.5))
        assertEquals("12", AttributeValueFormatter.format(12))
        assertEquals("1234567", AttributeValueFormatter.format(1234567L))
    }

    @Test
    fun booleansAreChinese() {
        assertEquals("是", AttributeValueFormatter.format(true))
        assertEquals("否", AttributeValueFormatter.format(false))
    }

    @Test
    fun instantUsesDeviceZone() {
        val instant = Instant.parse("2026-12-04T02:53:00Z")

        assertEquals("2026-12-04 10:53:00", AttributeValueFormatter.format(instant))
    }

    @Test
    fun localDateAndTimeAreFormatted() {
        assertEquals("2026-12-04", AttributeValueFormatter.format(LocalDate.of(2026, 12, 4)))
        assertEquals("10:53:00", AttributeValueFormatter.format(LocalTime.of(10, 53, 0)))
    }

    @Test
    fun offsetDateTimeIsConvertedToDeviceZone() {
        val value = OffsetDateTime.of(2026, 12, 4, 2, 53, 0, 0, ZoneOffset.UTC)

        assertEquals("2026-12-04 10:53:00", AttributeValueFormatter.format(value))
    }

    @Test
    fun stringsPassThrough() {
        assertEquals("宁波市", AttributeValueFormatter.format("宁波市"))
        assertEquals("", AttributeValueFormatter.format(""))
    }

    @Test
    fun nonFiniteNumbersKeepTheirText() {
        assertEquals("NaN", AttributeValueFormatter.format(Double.NaN))
        assertEquals("Infinity", AttributeValueFormatter.format(Double.POSITIVE_INFINITY))
    }
}
