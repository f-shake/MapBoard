package com.fshake.mapboard.domain.attribute

import com.fshake.mapboard.domain.model.AttributeFieldType
import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 属性值的文本解析与格式化。
 *
 * 这些规则直接决定“用户输入什么才算合法”，所以边界（空、负数、科学计数法、非法字符串、
 * 宽松日期写法）全部落到用例上，不靠设备手测。
 */
class AttributeValueTest {

    private fun ok(type: AttributeFieldType, text: String): AttributeValue =
        (AttributeText.parse(type, text) as AttributeParse.Ok).value

    private fun invalidMessage(type: AttributeFieldType, text: String): String =
        (AttributeText.parse(type, text) as AttributeParse.Invalid).message

    // ---- 文本 ----

    @Test
    fun textKeepsContentAsIsButBlankBecomesNull() {
        assertEquals(AttributeValue.Text("  abc  "), ok(AttributeFieldType.TEXT, "  abc  "))
        assertEquals(AttributeValue.Null, ok(AttributeFieldType.TEXT, "   "))
        assertEquals(AttributeValue.Null, ok(AttributeFieldType.TEXT, ""))
    }

    // ---- 整数 ----

    @Test
    fun integerParsesSignedValues() {
        assertEquals(AttributeValue.Integer(42), ok(AttributeFieldType.INTEGER, "42"))
        assertEquals(AttributeValue.Integer(-7), ok(AttributeFieldType.INTEGER, " -7 "))
        assertEquals(AttributeValue.Null, ok(AttributeFieldType.INTEGER, ""))
    }

    @Test
    fun integerRejectsDecimalAndGarbage() {
        assertEquals("请输入整数", invalidMessage(AttributeFieldType.INTEGER, "4.2"))
        assertEquals("请输入整数", invalidMessage(AttributeFieldType.INTEGER, "abc"))
    }

    @Test
    fun integerRejectsOverflow() {
        assertEquals("请输入整数", invalidMessage(AttributeFieldType.INTEGER, "99999999999999999999999"))
    }

    // ---- 小数 ----

    @Test
    fun floatParsesDecimalsAndScientificNotation() {
        assertEquals(AttributeValue.Float(1.5), ok(AttributeFieldType.FLOAT, "1.5"))
        assertEquals(AttributeValue.Float(100000.0), ok(AttributeFieldType.FLOAT, "1e5"))
        assertEquals(AttributeValue.Null, ok(AttributeFieldType.FLOAT, " "))
    }

    @Test
    fun floatRejectsNonFiniteText() {
        assertEquals("请输入小数", invalidMessage(AttributeFieldType.FLOAT, "NaN"))
        assertEquals("请输入小数", invalidMessage(AttributeFieldType.FLOAT, "Infinity"))
        assertEquals("请输入小数", invalidMessage(AttributeFieldType.FLOAT, "十二"))
    }

    // ---- 日期与日期时间 ----

    @Test
    fun dateAcceptsIsoAndLooseForm() {
        assertEquals(AttributeValue.Date(LocalDate.of(2026, 12, 6)), ok(AttributeFieldType.DATE, "2026-12-06"))
        assertEquals(AttributeValue.Date(LocalDate.of(2026, 12, 6)), ok(AttributeFieldType.DATE, "2026-12-6"))
        assertEquals(AttributeValue.Null, ok(AttributeFieldType.DATE, ""))
    }

    @Test
    fun dateRejectsImpossibleValues() {
        assertEquals("请选择日期", invalidMessage(AttributeFieldType.DATE, "2026-02-30"))
        assertEquals("请选择日期", invalidMessage(AttributeFieldType.DATE, "明天"))
    }

    @Test
    fun dateTimeAcceptsSpaceAndIsoForms() {
        val expected = AttributeValue.DateTime(LocalDateTime.of(2026, 12, 6, 8, 12, 39))
        assertEquals(expected, ok(AttributeFieldType.DATE_TIME, "2026-12-06 08:12:39"))
        assertEquals(expected, ok(AttributeFieldType.DATE_TIME, "2026-12-06T08:12:39"))
        assertEquals(
            AttributeValue.DateTime(LocalDateTime.of(2026, 12, 6, 8, 12, 0)),
            ok(AttributeFieldType.DATE_TIME, "2026-12-6 8:12"),
        )
    }

    @Test
    fun dateTimeRejectsGarbage() {
        assertEquals("请选择日期时间", invalidMessage(AttributeFieldType.DATE_TIME, "08:12"))
    }

    // ---- 只读类型 ----

    @Test
    fun readOnlyTypesNeverParseToValues() {
        assertEquals("系统字段，不可修改", invalidMessage(AttributeFieldType.OBJECT_ID, "1"))
        assertEquals("系统字段，不可修改", invalidMessage(AttributeFieldType.GUID, "x"))
        assertEquals("布尔字段暂不支持编辑", invalidMessage(AttributeFieldType.BOOLEAN, "true"))
        assertEquals("不支持编辑的字段类型", invalidMessage(AttributeFieldType.OTHER, "x"))
    }

    // ---- 格式化 ----

    @Test
    fun formatDropsTrailingZeroOfFloats() {
        assertEquals("1", AttributeText.format(AttributeValue.Float(1.0)))
        assertEquals("0.1", AttributeText.format(AttributeValue.Float(0.1)))
        assertEquals("100000", AttributeText.format(AttributeValue.Float(1e5)))
    }

    @Test
    fun formatUsesFixedPatternsForTemporalValues() {
        assertEquals("2026-12-06", AttributeText.format(AttributeValue.Date(LocalDate.of(2026, 12, 6))))
        assertEquals(
            "2026-12-06 08:12:39",
            AttributeText.format(AttributeValue.DateTime(LocalDateTime.of(2026, 12, 6, 8, 12, 39))),
        )
    }

    @Test
    fun formatOfNullIsEmptyString() {
        assertEquals("", AttributeText.format(AttributeValue.Null))
    }

    @Test
    fun formatThenParseRoundTrips() {
        val date = AttributeValue.Date(LocalDate.of(2020, 1, 1))
        val dateTime = AttributeValue.DateTime(LocalDateTime.of(2020, 1, 1, 23, 59, 59))
        val integer = AttributeValue.Integer(-12)
        val float = AttributeValue.Float(3.25)

        assertEquals(date, ok(AttributeFieldType.DATE, AttributeText.format(date)))
        assertEquals(dateTime, ok(AttributeFieldType.DATE_TIME, AttributeText.format(dateTime)))
        assertEquals(integer, ok(AttributeFieldType.INTEGER, AttributeText.format(integer)))
        assertEquals(float, ok(AttributeFieldType.FLOAT, AttributeText.format(float)))
    }

    // ---- 可编辑性规则 ----

    @Test
    fun creationAndModificationTimesAreReadOnly() {
        assertTrue(!AttributeRules.isEditable("CrtTime", AttributeFieldType.DATE_TIME))
        assertTrue(!AttributeRules.isEditable("MdfTime", AttributeFieldType.DATE_TIME))
        assertEquals("系统字段，由应用维护", AttributeRules.readOnlyHint("CrtTime", AttributeFieldType.DATE_TIME))
    }

    @Test
    fun userFieldsAreEditable() {
        assertTrue(AttributeRules.isEditable("名称", AttributeFieldType.TEXT))
        assertTrue(AttributeRules.isEditable("数量", AttributeFieldType.INTEGER))
        assertTrue(AttributeRules.isEditable("长度", AttributeFieldType.FLOAT))
        assertTrue(AttributeRules.isEditable("日期", AttributeFieldType.DATE))
        assertTrue(AttributeRules.isEditable("时间", AttributeFieldType.DATE_TIME))
        assertTrue(AttributeRules.readOnlyHint("名称", AttributeFieldType.TEXT) == null)
    }

    @Test
    fun objectIdAndGuidAreReadOnly() {
        assertTrue(!AttributeRules.isEditable("OBJECTID", AttributeFieldType.OBJECT_ID))
        assertTrue(!AttributeRules.isEditable("GlobalID", AttributeFieldType.GUID))
        assertInstanceOf(
            String::class.java,
            AttributeRules.readOnlyHint("OBJECTID", AttributeFieldType.OBJECT_ID),
        )
    }
}
