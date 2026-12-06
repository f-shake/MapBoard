package com.fshake.mapboard.domain.attribute

import com.fshake.mapboard.domain.model.AttributeFieldType
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

/**
 * 一个属性的值（与存储解耦）。
 *
 * 为什么不直接用 `Any?`：`AttributeValueFormatter` 在读的时候要按 `java.time.*` 分支，
 * 写的时候若也拿 `Any?`，类型错误只有到 SDK 里才炸。这里收敛成五类 + 空，
 * 让“字符串能不能变成整数”“日期怎么解析”都能在纯 JVM 上测。
 */
sealed interface AttributeValue {

    data class Text(val value: String) : AttributeValue

    data class Integer(val value: Long) : AttributeValue

    data class Float(val value: Double) : AttributeValue

    data class Date(val value: LocalDate) : AttributeValue

    data class DateTime(val value: LocalDateTime) : AttributeValue

    /** 真正的空值（不是空字符串）。写库时按 `null` 处理。 */
    data object Null : AttributeValue
}

/** 解析结果：要么是一个值，要么是一句可直接显示给用户的错误。 */
sealed interface AttributeParse {
    data class Ok(val value: AttributeValue) : AttributeParse

    data class Invalid(val message: String) : AttributeParse
}

/**
 * 值的文本形态与解析规则。
 *
 * 日期时间的文本一律带秒（`yyyy-MM-dd HH:mm:ss`）：GPX 与桌面端的显示口径都是这个，
 * 少一位的话“改完再打开”会看起来变了一次。
 */
object AttributeText {

    private val DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    /**
     * 解析用严格模式。
     *
     * 默认的 SMART 会把 `2026-02-30` 悄悄纠正成 `2026-02-28`——对录入来说这是错的：
     * 用户打错了日期，界面应该报错让他改，而不是替他改。
     */
    private val DATE_LOOSE = DateTimeFormatter.ofPattern("uuuu-M-d")
        .withResolverStyle(ResolverStyle.STRICT)
    private val DATE_TIME_LOOSE = DateTimeFormatter.ofPattern("uuuu-M-d H:mm")
        .withResolverStyle(ResolverStyle.STRICT)
    private val DATE_TIME_LOOSE_WITH_SECONDS = DateTimeFormatter.ofPattern("uuuu-M-d H:mm:ss")
        .withResolverStyle(ResolverStyle.STRICT)

    fun format(value: AttributeValue): String = when (value) {
        is AttributeValue.Text -> value.value
        is AttributeValue.Integer -> value.value.toString()
        is AttributeValue.Float -> number(value.value)
        is AttributeValue.Date -> DATE.format(value.value)
        is AttributeValue.DateTime -> DATE_TIME.format(value.value)
        AttributeValue.Null -> ""
    }

    /** 与 `AttributeValueFormatter.number` 同口径：去掉 `.0` 尾巴，不用科学计数法。 */
    fun number(value: Double): String {
        if (!value.isFinite()) {
            return value.toString()
        }
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
    }

    fun parse(type: AttributeFieldType, text: String): AttributeParse {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            return AttributeParse.Ok(AttributeValue.Null)
        }
        return when (type) {
            AttributeFieldType.TEXT -> AttributeParse.Ok(AttributeValue.Text(text))
            AttributeFieldType.INTEGER -> trimmed.toLongOrNull()
                ?.let { AttributeParse.Ok(AttributeValue.Integer(it)) }
                ?: AttributeParse.Invalid("请输入整数")

            AttributeFieldType.FLOAT -> trimmed.toDoubleOrNull()
                ?.takeIf { it.isFinite() }
                ?.let { AttributeParse.Ok(AttributeValue.Float(it)) }
                ?: AttributeParse.Invalid("请输入小数")

            AttributeFieldType.DATE -> parseDate(trimmed)
                ?.let { AttributeParse.Ok(AttributeValue.Date(it)) }
                ?: AttributeParse.Invalid("请选择日期")

            AttributeFieldType.DATE_TIME -> parseDateTime(trimmed)
                ?.let { AttributeParse.Ok(AttributeValue.DateTime(it)) }
                ?: AttributeParse.Invalid("请选择日期时间")

            // 下面几类在 [AttributeRules] 里就是只读的，解析成错误只是兜底
            AttributeFieldType.BOOLEAN -> AttributeParse.Invalid("布尔字段暂不支持编辑")
            AttributeFieldType.OBJECT_ID, AttributeFieldType.GUID -> AttributeParse.Invalid("系统字段，不可修改")
            AttributeFieldType.OTHER -> AttributeParse.Invalid("不支持编辑的字段类型")
        }
    }

    private fun parseDate(text: String): LocalDate? =
        runCatching { LocalDate.parse(text, DateTimeFormatter.ISO_LOCAL_DATE) }.getOrNull()
            ?: runCatching { LocalDate.parse(text, DATE_LOOSE) }.getOrNull()

    private fun parseDateTime(text: String): LocalDateTime? =
        runCatching { LocalDateTime.parse(text.replace(' ', 'T')) }.getOrNull()
            ?: runCatching { LocalDateTime.parse(text, DATE_TIME_LOOSE) }.getOrNull()
            ?: runCatching { LocalDateTime.parse(text, DATE_TIME_LOOSE_WITH_SECONDS) }.getOrNull()
}

/**
 * 哪些字段允许在属性编辑器里改。
 *
 * `CrtTime` / `MdfTime` 与桌面端的口径一致但更严格：桌面允许在属性表里改，安卓端把它们
 * 交给系统维护（新建补 `CrtTime`、更新覆盖 `MdfTime`），避免一次手改被下一次保存覆盖，
 * 让人以为“改了没用”。
 */
object AttributeRules {

    const val CREATE_TIME_FIELD: String = "CrtTime"
    const val MODIFIED_TIME_FIELD: String = "MdfTime"

    fun isEditable(name: String, type: AttributeFieldType): Boolean {
        if (name == CREATE_TIME_FIELD || name == MODIFIED_TIME_FIELD) {
            return false
        }
        return when (type) {
            AttributeFieldType.TEXT,
            AttributeFieldType.INTEGER,
            AttributeFieldType.FLOAT,
            AttributeFieldType.DATE,
            AttributeFieldType.DATE_TIME,
            -> true

            AttributeFieldType.BOOLEAN,
            AttributeFieldType.OBJECT_ID,
            AttributeFieldType.GUID,
            AttributeFieldType.OTHER,
            -> false
        }
    }

    fun readOnlyHint(name: String, type: AttributeFieldType): String? = when {
        name == CREATE_TIME_FIELD || name == MODIFIED_TIME_FIELD -> "系统字段，由应用维护"
        type == AttributeFieldType.OBJECT_ID || type == AttributeFieldType.GUID -> "系统字段，不可修改"
        type == AttributeFieldType.BOOLEAN -> "布尔字段暂不支持编辑"
        type == AttributeFieldType.OTHER -> "不支持编辑的字段类型"
        else -> null
    }
}

/**
 * 属性抽屉里的一行。
 *
 * [text] 是输入框里的原文，[error] 是这一行的校验结果——两者分开存，是为了让用户输错时
 * 输入内容不被清掉（清掉重输是移动端最恼人的交互之一）。
 */
data class AttributeDraft(
    val name: String,
    val displayName: String,
    val type: AttributeFieldType,
    val text: String,
    val editable: Boolean,
    val hint: String? = null,
    val error: String? = null,
) {
    /** 改输入框内容：立刻校验，但不拦输入（错误只显示、不还原）。 */
    fun withText(newText: String): AttributeDraft {
        if (!editable) {
            return this
        }
        val parsed = AttributeText.parse(type, newText)
        return copy(text = newText, error = (parsed as? AttributeParse.Invalid)?.message)
    }

    /** 当前文本解析出的值；解析失败返回 null（调用方据此拦保存）。 */
    fun value(): AttributeValue? = when (val parsed = AttributeText.parse(type, text)) {
        is AttributeParse.Ok -> parsed.value
        is AttributeParse.Invalid -> null
    }

    companion object {
        fun from(
            name: String,
            displayName: String,
            type: AttributeFieldType,
            value: AttributeValue,
        ): AttributeDraft = AttributeDraft(
            name = name,
            displayName = displayName,
            type = type,
            // Esri 的 Date 字段读回来是带时分秒的 Instant，但编辑框按日期处理。
            // 不按字段类型裁剪的话，文本会变成 “2026-09-13 00:00:00”，再解析回去必失败，
            // 于是整单保存被拦下（哪怕用户只改了别的字段）。
            text = when {
                type == AttributeFieldType.DATE && value is AttributeValue.DateTime ->
                    AttributeText.format(AttributeValue.Date(value.value.toLocalDate()))

                else -> AttributeText.format(value)
            },
            editable = AttributeRules.isEditable(name, type),
            hint = AttributeRules.readOnlyHint(name, type),
        )
    }
}
