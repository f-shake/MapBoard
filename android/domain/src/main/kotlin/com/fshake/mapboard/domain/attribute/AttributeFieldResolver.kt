package com.fshake.mapboard.domain.attribute

import com.fshake.mapboard.contract.layers.FieldInfo
import com.fshake.mapboard.contract.layers.FieldInfoType
import com.fshake.mapboard.domain.model.AttributeField
import com.fshake.mapboard.domain.model.AttributeFieldType

/** 表结构给的一列（由 `:data` 从 Esri `Field` 转换而来，保持领域层不认识 Esri）。 */
data class TableField(
    val name: String,
    val alias: String,
    val type: AttributeFieldType,
)

/**
 * 决定属性表显示哪些列、列名怎么取、顺序如何。
 *
 * 口径：`layers.json` 的 `Fields[]` 是唯一可靠的显示名来源（真实库里 178 个字段只有 67 个有别名），
 * 所以先按它的顺序与 `DisplayName` 排，再用表结构补两件事——JSON 里没有的列（追加在后）、
 * 以及 JSON 没写对的类型。ID 列一律不显示。
 */
object AttributeFieldResolver {

    private val ID_NAMES = setOf("fid", "id", "objectid", "objectid_1", "oid")

    fun resolve(jsonFields: List<FieldInfo>, tableFields: List<TableField>): List<AttributeField> {
        val tableByName = tableFields.associateBy { it.name }
        val result = ArrayList<AttributeField>(jsonFields.size + tableFields.size)
        val used = HashSet<String>()

        for (json in jsonFields) {
            val name = json.name?.takeIf { it.isNotBlank() } ?: continue
            val table = tableByName[name]
            val type = table?.type ?: typeOf(json.type)
            if (isHidden(name, type) || !used.add(name)) {
                continue
            }
            result += AttributeField(
                name = name,
                displayName = displayName(json.displayName, table?.alias, name),
                type = type,
            )
        }
        for (table in tableFields) {
            if (isHidden(table.name, table.type) || !used.add(table.name)) {
                continue
            }
            result += AttributeField(
                name = table.name,
                displayName = displayName(null, table.alias, table.name),
                type = table.type,
            )
        }
        return result
    }

    fun isHidden(name: String, type: AttributeFieldType): Boolean {
        if (type == AttributeFieldType.OBJECT_ID || type == AttributeFieldType.GUID) {
            return true
        }
        return name.lowercase() in ID_NAMES
    }

    private fun displayName(fromJson: String?, fromTable: String?, fallback: String): String = when {
        !fromJson.isNullOrBlank() -> fromJson
        !fromTable.isNullOrBlank() -> fromTable
        else -> fallback
    }

    private fun typeOf(value: Int): AttributeFieldType = when (value) {
        FieldInfoType.INTEGER.value -> AttributeFieldType.INTEGER
        FieldInfoType.FLOAT.value -> AttributeFieldType.FLOAT
        FieldInfoType.DATE.value -> AttributeFieldType.DATE
        FieldInfoType.DATE_TIME.value -> AttributeFieldType.DATE_TIME
        FieldInfoType.TEXT.value -> AttributeFieldType.TEXT
        else -> AttributeFieldType.OTHER
    }
}
