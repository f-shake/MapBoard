package com.fshake.mapboard.data.map

import com.arcgismaps.data.FieldType
import com.fshake.mapboard.domain.attribute.AttributeValue
import com.fshake.mapboard.domain.model.AttributeFieldType
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Esri 字段类型与属性值的双向映射。
 *
 * 这一层错了的后果是“写进库里看着是 5.0，导出到桌面变成 5”——不会崩，但数据走样，
 * 所以每个分支都单独断言。
 */
class EsriAttributeMapperTest {

    private val zone: ZoneId = ZoneId.systemDefault()

    // ---- 字段类型 ----

    @Test
    fun fieldTypesMapToDomainTypes() {
        assertEquals(AttributeFieldType.OBJECT_ID, EsriAttributeMapper.toFieldType(FieldType.Oid))
        assertEquals(AttributeFieldType.GUID, EsriAttributeMapper.toFieldType(FieldType.GlobalId))
        assertEquals(AttributeFieldType.GUID, EsriAttributeMapper.toFieldType(FieldType.Guid))
        assertEquals(AttributeFieldType.INTEGER, EsriAttributeMapper.toFieldType(FieldType.Int64))
        assertEquals(AttributeFieldType.FLOAT, EsriAttributeMapper.toFieldType(FieldType.Float64))
        assertEquals(AttributeFieldType.DATE, EsriAttributeMapper.toFieldType(FieldType.Date))
        assertEquals(AttributeFieldType.DATE, EsriAttributeMapper.toFieldType(FieldType.DateOnly))
        assertEquals(AttributeFieldType.DATE_TIME, EsriAttributeMapper.toFieldType(FieldType.TimestampOffset))
        assertEquals(AttributeFieldType.TEXT, EsriAttributeMapper.toFieldType(FieldType.Text))
        assertEquals(AttributeFieldType.OTHER, EsriAttributeMapper.toFieldType(FieldType.TimeOnly))
    }

    @Test
    fun objectIdAndGuidFieldsAreNotWritable() {
        assertFalse(EsriAttributeMapper.isWritableFieldType(FieldType.Oid))
        assertFalse(EsriAttributeMapper.isWritableFieldType(FieldType.GlobalId))
        assertFalse(EsriAttributeMapper.isWritableFieldType(FieldType.Guid))
        assertTrue(EsriAttributeMapper.isWritableFieldType(FieldType.Text))
        assertTrue(EsriAttributeMapper.isWritableFieldType(FieldType.Date))
    }

    // ---- 读 ----

    @Test
    fun nullBecomesNullValue() {
        assertEquals(AttributeValue.Null, EsriAttributeMapper.toDomain(null))
    }

    @Test
    fun numbersBecomeIntegerOrFloat() {
        assertEquals(AttributeValue.Integer(7), EsriAttributeMapper.toDomain(7))
        assertEquals(AttributeValue.Integer(7), EsriAttributeMapper.toDomain(7L))
        assertEquals(AttributeValue.Integer(7), EsriAttributeMapper.toDomain(7.toShort()))
        assertEquals(AttributeValue.Float(1.5), EsriAttributeMapper.toDomain(1.5))
        assertEquals(AttributeValue.Float(1.5), EsriAttributeMapper.toDomain(1.5f))
    }

    @Test
    fun temporalValuesBecomeDateOrDateTime() {
        assertEquals(
            AttributeValue.Date(LocalDate.of(2026, 12, 6)),
            EsriAttributeMapper.toDomain(LocalDate.of(2026, 12, 6)),
        )
        val instant = Instant.parse("2026-12-06T00:12:39Z")
        assertEquals(
            AttributeValue.DateTime(LocalDateTime.ofInstant(instant, zone)),
            EsriAttributeMapper.toDomain(instant),
        )
    }

    @Test
    fun booleansBecomeReadableText() {
        assertEquals(AttributeValue.Text("是"), EsriAttributeMapper.toDomain(true))
        assertEquals(AttributeValue.Text("否"), EsriAttributeMapper.toDomain(false))
    }

    // ---- 写 ----

    @Test
    fun nullWritesAsNull() {
        assertNull(EsriAttributeMapper.toEsri(AttributeValue.Null, FieldType.Text))
    }

    @Test
    fun scalarValuesWriteThrough() {
        assertEquals("abc", EsriAttributeMapper.toEsri(AttributeValue.Text("abc"), FieldType.Text))
        assertEquals(12L, EsriAttributeMapper.toEsri(AttributeValue.Integer(12), FieldType.Int64))
        assertEquals(1.25, EsriAttributeMapper.toEsri(AttributeValue.Float(1.25), FieldType.Float64))
    }

    @Test
    fun dateWritesAsInstantForDateFields() {
        val date = LocalDate.of(2026, 12, 6)

        val written = EsriAttributeMapper.toEsri(AttributeValue.Date(date), FieldType.Date)

        assertEquals(date.atStartOfDay(zone).toInstant(), written)
    }

    @Test
    fun dateWritesAsLocalDateForDateOnlyFields() {
        val date = LocalDate.of(2026, 12, 6)

        val written = EsriAttributeMapper.toEsri(AttributeValue.Date(date), FieldType.DateOnly)

        assertEquals(date, written)
    }

    @Test
    fun dateTimeWritesAsInstantForDateFields() {
        val dateTime = LocalDateTime.of(2026, 12, 6, 8, 12, 39)

        val written = EsriAttributeMapper.toEsri(AttributeValue.DateTime(dateTime), FieldType.Date)

        assertEquals(dateTime.atZone(zone).toInstant(), written)
    }

    @Test
    fun dateTimeRoundTripsThroughInstant() {
        val original = AttributeValue.DateTime(LocalDateTime.of(2026, 12, 6, 8, 12, 39))

        val written = EsriAttributeMapper.toEsri(original, FieldType.Date)

        assertEquals(original, EsriAttributeMapper.toDomain(written))
    }

    @Test
    fun temporalValuesWriteAsTextWhenFieldIsText() {
        // 样本库里 CrtTime 就是 Text 字段：写时间对象会报类型不匹配，只能写文本
        assertEquals(
            "2026-12-06",
            EsriAttributeMapper.toEsri(AttributeValue.Date(LocalDate.of(2026, 12, 6)), FieldType.Text),
        )
        assertEquals(
            "2026-12-06 08:12:39",
            EsriAttributeMapper.toEsri(
                AttributeValue.DateTime(LocalDateTime.of(2026, 12, 6, 8, 12, 39)),
                FieldType.Text,
            ),
        )
    }
}
