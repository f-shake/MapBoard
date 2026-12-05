package com.fshake.mapboard.domain.tiles

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * URL 模板：两种占位符顺序、大小写、缺占位符判无效。
 */
class TileTemplateTest {

    @Test
    fun zxyOrder() {
        val template = TileUrlTemplate.parse("https://tile.example.com/{z}/{x}/{y}.png")!!

        assertEquals("https://tile.example.com/14/13500/6788.png", template.url(14, 13500, 6788))
    }

    @Test
    fun zyxOrderForEsriImagery() {
        val template = TileUrlTemplate.parse(
            "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}",
        )!!

        assertEquals(
            "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/14/6788/13500",
            template.url(14, 13500, 6788),
        )
    }

    @Test
    fun placeholdersAreCaseInsensitive() {
        val template = TileUrlTemplate.parse("https://x/{Z}/{X}/{Y}.png")!!

        assertEquals("https://x/3/1/2.png", template.url(3, 1, 2))
    }

    @Test
    fun missingPlaceholderIsRejected() {
        assertNull(TileUrlTemplate.parse("https://x/{z}/{x}.png"))
        assertNull(TileUrlTemplate.parse("https://x/tiles.png"))
        assertFalse(TileUrlTemplate.isValid("https://x/{y}/{z}"))
    }

    @Test
    fun blankTemplateIsRejected() {
        assertNull(TileUrlTemplate.parse(null))
        assertNull(TileUrlTemplate.parse("   "))
    }

    @Test
    fun repeatedPlaceholdersAreReplacedEverywhere() {
        val template = TileUrlTemplate.parse("https://x/{z}/{x}/{y}?z={z}")!!

        assertEquals("https://x/5/2/3?z=5", template.url(5, 2, 3))
        assertTrue(template.raw.contains("{z}"))
    }
}
