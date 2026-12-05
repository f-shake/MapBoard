package com.fshake.mapboard.domain.attribute

import com.fshake.mapboard.contract.layers.FieldInfo
import com.fshake.mapboard.domain.model.AttributeFieldType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 属性表列：显示名三级回落、ID 列隐藏、表里多出来的列追加在后。
 */
class AttributeFieldResolverTest {

    private fun json(name: String?, display: String = "", type: Int = 3) =
        FieldInfo(name = name, displayName = display, type = type)

    private fun table(name: String, alias: String = "", type: AttributeFieldType = AttributeFieldType.TEXT) =
        TableField(name = name, alias = alias, type = type)

    @Test
    fun jsonDisplayNameWins() {
        val fields = AttributeFieldResolver.resolve(
            listOf(json("Name", "名称")),
            listOf(table("Name", "NameAlias")),
        )

        assertEquals("名称", fields.single().displayName)
    }

    @Test
    fun tableAliasUsedWhenJsonDisplayNameBlank() {
        val fields = AttributeFieldResolver.resolve(
            listOf(json("Name", "")),
            listOf(table("Name", "别名")),
        )

        assertEquals("别名", fields.single().displayName)
    }

    @Test
    fun nameUsedWhenNoDisplayNameAnywhere() {
        val fields = AttributeFieldResolver.resolve(listOf(json("Name")), emptyList())

        assertEquals("Name", fields.single().displayName)
    }

    @Test
    fun idFieldsAreHidden() {
        val fields = AttributeFieldResolver.resolve(
            listOf(json("OBJECTID", "对象 ID", type = 0), json("Name", "名称")),
            listOf(
                table("OBJECTID", type = AttributeFieldType.OBJECT_ID),
                table("GlobalID", type = AttributeFieldType.GUID),
                table("Name"),
            ),
        )

        assertEquals(listOf("Name"), fields.map { it.name })
        assertTrue(AttributeFieldResolver.isHidden("fid", AttributeFieldType.INTEGER))
        assertFalse(AttributeFieldResolver.isHidden("Name", AttributeFieldType.TEXT))
    }

    @Test
    fun tableOnlyFieldsAreAppendedInTableOrder() {
        val fields = AttributeFieldResolver.resolve(
            listOf(json("Name")),
            listOf(table("Name"), table("Date"), table("Machine")),
        )

        assertEquals(listOf("Name", "Date", "Machine"), fields.map { it.name })
    }

    @Test
    fun duplicateNamesAreNotRepeated() {
        val fields = AttributeFieldResolver.resolve(
            listOf(json("Name"), json("Name")),
            listOf(table("Name")),
        )

        assertEquals(1, fields.size)
    }

    @Test
    fun tableTypeOverridesJsonType() {
        val fields = AttributeFieldResolver.resolve(
            listOf(json("Date", type = 3)),
            listOf(table("Date", type = AttributeFieldType.DATE_TIME)),
        )

        assertEquals(AttributeFieldType.DATE_TIME, fields.single().type)
    }

    @Test
    fun jsonWithoutTableUsesJsonType() {
        val fields = AttributeFieldResolver.resolve(listOf(json("Count", type = 0)), emptyList())

        assertEquals(AttributeFieldType.INTEGER, fields.single().type)
    }
}
