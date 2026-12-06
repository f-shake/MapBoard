package com.fshake.mapboard.data.map

import com.arcgismaps.data.FieldType
import com.fshake.mapboard.domain.attribute.AttributeValue
import com.fshake.mapboard.domain.model.AttributeFieldType
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId

/**
 * Esri 字段/值 ↔ 领域属性值。
 *
 * 为什么单独一层：`Feature.attributes` 里放的是 `Any?`（字符串、`Long`、`Double`、`Instant`…），
 * 直接写错类型只会在 SDK 深处炸；而解析、校验、显示都要用领域类型。把“进”和“出”各写一次、
 * 集中在这里，纯 JVM 可测（不引用任何 Esri 运行时对象，只认 `FieldType` 这个枚举）。
 *
 * 时间口径：只在出库时把 `LocalDateTime` 按设备时区转 `Instant`（与 Esri 的 Date 字段一致），
 * 读回来再转回本地——这样“改完再打开”看到的是同一个钟点，不会因为时区差 8 小时。
 */
object EsriAttributeMapper {

    /** 文本字段里的日期时间写法，与领域层的显示口径一致。 */
    private val DATE_TIME_TEXT = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    fun toFieldType(fieldType: FieldType): AttributeFieldType = when (fieldType) {
        FieldType.Oid -> AttributeFieldType.OBJECT_ID
        FieldType.GlobalId, FieldType.Guid -> AttributeFieldType.GUID
        FieldType.Int16, FieldType.Int32, FieldType.Int64 -> AttributeFieldType.INTEGER
        FieldType.Float32, FieldType.Float64 -> AttributeFieldType.FLOAT
        FieldType.Date, FieldType.DateOnly -> AttributeFieldType.DATE
        FieldType.TimeOnly -> AttributeFieldType.OTHER
        FieldType.TimestampOffset -> AttributeFieldType.DATE_TIME
        FieldType.Text -> AttributeFieldType.TEXT
        else -> AttributeFieldType.OTHER
    }

    /** 读：把 `Feature.attributes` 里的原始值收敛成 [AttributeValue]。 */
    fun toDomain(value: Any?): AttributeValue = when (value) {
        null -> AttributeValue.Null
        is String -> AttributeValue.Text(value)
        is Boolean -> AttributeValue.Text(if (value) "是" else "否")
        is Int, is Long, is Short, is Byte -> AttributeValue.Integer((value as Number).toLong())
        is Float, is Double -> AttributeValue.Float((value as Number).toDouble())
        is Instant -> AttributeValue.DateTime(LocalDateTime.ofInstant(value, ZoneId.systemDefault()))
        is OffsetDateTime -> AttributeValue.DateTime(
            LocalDateTime.ofInstant(value.toInstant(), ZoneId.systemDefault()),
        )
        is LocalDate -> AttributeValue.Date(value)
        is LocalDateTime -> AttributeValue.DateTime(value)
        is LocalTime -> AttributeValue.Text(value.toString())
        else -> AttributeValue.Text(value.toString())
    }

    /**
     * 写：把领域值变成字段能接受的类型。
     *
     * `DateOnly` / `TimeOnly` / `TimestampOffset` 是 Esri 的细分类型，样本库里主要是 Date，
     * 但这几支必须写全——写错类型 SDK 会抛，而那时已经进到写库事务里了。
     */
    fun toEsri(value: AttributeValue, fieldType: FieldType): Any? = when (value) {
        AttributeValue.Null -> null
        is AttributeValue.Text -> value.value
        is AttributeValue.Integer -> value.value
        is AttributeValue.Float -> value.value
        is AttributeValue.Date -> when (fieldType) {
            FieldType.DateOnly -> value.value
            FieldType.Date -> value.value.atStartOfDay(ZoneId.systemDefault()).toInstant()
            FieldType.TimestampOffset -> value.value.atStartOfDay(ZoneId.systemDefault()).toOffsetDateTime()
            // 时间字段被建成文本的库并不少见（样本里 CrtTime 就是 Text），按文本写才不炸
            FieldType.Text -> value.value.format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE)
            else -> value.value.atStartOfDay(ZoneId.systemDefault()).toInstant()
        }

        is AttributeValue.DateTime -> when (fieldType) {
            FieldType.DateOnly -> value.value.toLocalDate()
            FieldType.TimeOnly -> value.value.toLocalTime()
            FieldType.Date -> value.value.atZone(ZoneId.systemDefault()).toInstant()
            FieldType.TimestampOffset -> value.value.atZone(ZoneId.systemDefault()).toOffsetDateTime()
            FieldType.Text -> value.value.format(DATE_TIME_TEXT)
            else -> value.value.atZone(ZoneId.systemDefault()).toInstant()
        }
    }

    /**
     * 字段类型是否允许写。
     *
     * 除了 `layers.json` 的 `interaction.canEdit`，字段本身也有“能不能写”的区分：
     * OID 由库分配、GUID 由库生成，编辑器不能改。
     */
    fun isWritableFieldType(fieldType: FieldType): Boolean = fieldType != FieldType.Oid &&
        fieldType != FieldType.GlobalId &&
        fieldType != FieldType.Guid

    /**
     * 这个字段能不能收“时间”值：时间类型按类型写，文本类型写同样的文本形态。
     *
     * 样本库里 `CrtTime` 被建成了 Text（2026-12-06 实测），只认时间类型会让新建要素
     * 永远没有创建时间。
     */
    fun isTemporalOrText(fieldType: FieldType): Boolean = fieldType == FieldType.Text ||
        fieldType == FieldType.Date ||
        fieldType == FieldType.DateOnly ||
        fieldType == FieldType.TimeOnly ||
        fieldType == FieldType.TimestampOffset
}
