package com.fshake.mapboard.data.basemap

import com.fshake.mapboard.domain.error.ProjectError
import com.fshake.mapboard.domain.model.BasemapKind
import com.fshake.mapboard.domain.model.BasemapRef
import com.fshake.mapboard.domain.model.CustomBasemap
import com.fshake.mapboard.domain.model.MapSettings
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 底图目录：合并顺序、回落、id 递增、模板校验。 */
class BasemapCatalogTest {

    private val catalog = BasemapCatalog()

    private fun settings(vararg custom: CustomBasemap) = MapSettings(customBasemaps = custom.toList())

    @Test
    fun builtinComesFirstThenCustom() {
        val list = catalog.catalog(
            settings(CustomBasemap("custom-1", "我的", "https://x/{z}/{x}/{y}")),
        )

        assertEquals(listOf("esri-imagery", "custom-1"), list.map { it.id })
        assertTrue(list.first().isBuiltin)
        assertTrue(!list.last().isBuiltin)
    }

    @Test
    fun resolveUsesSelectedCustom() {
        val settings = settings(CustomBasemap("custom-1", "我的", "https://x/{z}/{x}/{y}"))
            .copy(selectedBasemap = BasemapRef(BasemapKind.Custom, "custom-1"))

        assertEquals("我的", catalog.resolve(settings).name)
    }

    @Test
    fun resolveFallsBackToBuiltinWhenMissing() {
        val settings = MapSettings(selectedBasemap = BasemapRef(BasemapKind.Custom, "不存在"))

        assertEquals("esri-imagery", catalog.resolve(settings).id)
    }

    @Test
    fun nextCustomIdIncrementsPastHighest() {
        val settings = settings(
            CustomBasemap("custom-1", "a", "https://x/{z}/{x}/{y}"),
            CustomBasemap("custom-7", "b", "https://y/{z}/{x}/{y}"),
        )

        assertEquals("custom-8", catalog.nextCustomId(settings))
        assertEquals("custom-1", catalog.nextCustomId(MapSettings.DEFAULT))
    }

    @Test
    fun validateRejectsBlankName() {
        val error = catalog.validate("  ", "https://x/{z}/{x}/{y}") as ProjectError.CustomBasemapInvalid

        assertTrue(error.userMessage().contains("名称"))
    }

    @Test
    fun validateRejectsMissingPlaceholders() {
        val error = catalog.validate("我的", "https://x/{z}/{x}") as ProjectError.CustomBasemapInvalid

        assertTrue(error.userMessage().contains("{y}"))
    }

    @Test
    fun validateAcceptsZyxTemplate() {
        assertNull(catalog.validate("影像", "https://x/{z}/{y}/{x}"))
    }
}
