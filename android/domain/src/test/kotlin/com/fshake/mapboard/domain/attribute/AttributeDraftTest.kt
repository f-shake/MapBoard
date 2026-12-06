package com.fshake.mapboard.domain.attribute

import com.fshake.mapboard.domain.model.AttributeFieldType
import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 属性草稿：可编辑性、边输边校验、取值。
 *
 * 重点测“输错时文字不清空”与“只读字段点了也改不动”这两条——它们决定抽屉里
 * 用户能不能顺畅改完一个字段。
 */
class AttributeDraftTest {

    private fun draft(
        name: String = "名称",
        type: AttributeFieldType = AttributeFieldType.TEXT,
        value: AttributeValue = AttributeValue.Null,
    ) = AttributeDraft.from(name = name, displayName = name, type = type, value = value)

    @Test
    fun editableFieldsGetEditableFlag() {
        assertTrue(draft(type = AttributeFieldType.TEXT).editable)
        assertTrue(draft(type = AttributeFieldType.INTEGER).editable)
        assertTrue(draft(type = AttributeFieldType.FLOAT).editable)
        assertTrue(draft(type = AttributeFieldType.DATE).editable)
        assertTrue(draft(type = AttributeFieldType.DATE_TIME).editable)
    }

    @Test
    fun systemFieldsAreReadOnlyWithHint() {
        val created = draft(name = "CrtTime", type = AttributeFieldType.DATE_TIME)
        assertFalse(created.editable)
        assertEquals("系统字段，由应用维护", created.hint)

        val objectId = draft(name = "OBJECTID", type = AttributeFieldType.OBJECT_ID)
        assertFalse(objectId.editable)
        assertEquals("系统字段，不可修改", objectId.hint)
    }

    @Test
    fun readOnlyDraftIgnoresTyping() {
        val created = draft(name = "CrtTime", type = AttributeFieldType.DATE_TIME)

        val typed = created.withText("2020-01-01 00:00:00")

        assertSame(created, typed)
    }

    @Test
    fun invalidTypingKeepsTextAndRecordsError() {
        val integer = draft(type = AttributeFieldType.INTEGER)

        val typed = integer.withText("abc")

        assertEquals("abc", typed.text)
        assertEquals("请输入整数", typed.error)
        assertNull(typed.value())
    }

    @Test
    fun validTypingClearsPreviousError() {
        val integer = draft(type = AttributeFieldType.INTEGER)

        val fixed = integer.withText("abc").withText("12")

        assertEquals("12", fixed.text)
        assertNull(fixed.error)
        assertEquals(AttributeValue.Integer(12), fixed.value())
    }

    @Test
    fun emptyTypingMeansNullValue() {
        val date = draft(type = AttributeFieldType.DATE, value = AttributeValue.Date(LocalDate.of(2026, 1, 1)))

        val cleared = date.withText("")

        assertEquals("", cleared.text)
        assertNull(cleared.error)
        assertEquals(AttributeValue.Null, cleared.value())
    }

    @Test
    fun initialTextComesFromValue() {
        val text = draft(type = AttributeFieldType.FLOAT, value = AttributeValue.Float(1.0))
        assertEquals("1", text.text)

        val date = draft(type = AttributeFieldType.DATE, value = AttributeValue.Date(LocalDate.of(2026, 12, 6)))
        assertEquals("2026-12-06", date.text)
    }

    @Test
    fun dateFieldDropTimePartWhenValueIsDateTime() {
        // Esri 的 Date 字段读回来是带时分秒的 Instant；编辑框只该显示日期，
        // 否则文本变成 “2026-09-13 00:00:00”，再解析回 DATE 必失败、整单保存被拦
        val date = draft(
            type = AttributeFieldType.DATE,
            value = AttributeValue.DateTime(LocalDateTime.of(2026, 9, 13, 8, 30, 15)),
        )

        assertEquals("2026-09-13", date.text)
        assertNull(date.error)
        assertEquals(AttributeValue.Date(LocalDate.of(2026, 9, 13)), date.value())
    }

    @Test
    fun whitespaceOnlyTextIsNullNotError() {
        val text = draft(type = AttributeFieldType.INTEGER)

        val typed = text.withText("   ")

        assertNull(typed.error)
        assertEquals(AttributeValue.Null, typed.value())
    }
}
