package com.fshake.mapboard.contract

import com.fshake.mapboard.contract.color.DotNetColorParser
import com.fshake.mapboard.contract.color.MbColor
import com.fshake.mapboard.contract.color.NamedColors
import com.fshake.mapboard.contract.layers.LayersCodec
import com.fshake.mapboard.contract.layers.LayersDecodeResult
import com.fshake.mapboard.contract.layers.LayersWarning
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * .NET ColorConverter 文法的解析用例。
 *
 * 期望 ARGB 从 expectations.json 的 colorCases 读，避免在测试里另抄一份口径。
 */
class ColorParserTest {

    private fun expectedArgb(input: String): Int =
        ContractTestFixtures.colorCase(input).toLong(16).toInt()

    @Test
    fun parsesThreePartAsOpaqueRgb() {
        val parsed = DotNetColorParser.parse("227, 108, 9")
        assertEquals(expectedArgb("227, 108, 9"), parsed.color.argb)
        assertEquals(0xFFE36C09.toInt(), parsed.color.argb)
        assertNull(parsed.unknownName)
    }

    @Test
    fun parsesFourPartAsArgbNotRgba() {
        val parsed = DotNetColorParser.parse("187, 18, 237, 237")
        assertEquals(expectedArgb("187, 18, 237, 237"), parsed.color.argb)
        assertEquals(0xBB12EDED.toInt(), parsed.color.argb)
        assertTrue(parsed.color.argb != 0xEDBB12ED.toInt(), "4 段必须是 A,R,G,B，不是 R,G,B,A")
        assertEquals(187, parsed.color.alpha)
        assertEquals(18, parsed.color.red)
        assertEquals(237, parsed.color.green)
        assertEquals(237, parsed.color.blue)

        // 4 段的其它两个真实取值，同样从 expectations.json 读期望。
        assertEquals(expectedArgb("102, 0, 128, 0"), DotNetColorParser.parse("102, 0, 128, 0").color.argb)
        assertEquals(0x66008000, DotNetColorParser.parse("102, 0, 128, 0").color.argb)
        assertEquals(expectedArgb("0, 0, 128, 0"), DotNetColorParser.parse("0, 0, 128, 0").color.argb)
        assertEquals(0x00008000, DotNetColorParser.parse("0, 0, 128, 0").color.argb)
    }

    @Test
    fun transparentIsAlphaZeroWhiteRgb() {
        val parsed = DotNetColorParser.parse("Transparent")
        assertEquals(expectedArgb("Transparent"), parsed.color.argb)
        assertEquals(MbColor.TRANSPARENT, parsed.color)
        assertEquals(0x00FFFFFF, parsed.color.argb)
        assertEquals(0, parsed.color.alpha)
        assertEquals(255, parsed.color.red)
        assertEquals(255, parsed.color.green)
        assertEquals(255, parsed.color.blue)
    }

    @Test
    fun namedColorsAreCaseInsensitive() {
        assertEquals(MbColor.CORNSILK, DotNetColorParser.parse("cornsilk").color)
        assertEquals(MbColor.CORNSILK, DotNetColorParser.parse("CORNSILK").color)
        assertEquals(MbColor.CORNSILK.argb, expectedArgb("Cornsilk"))
    }

    @Test
    fun emptyStringIsColorEmpty() {
        val parsed = DotNetColorParser.parse("")
        assertEquals(expectedArgb(""), parsed.color.argb)
        assertEquals(0, parsed.color.argb)
        assertEquals(MbColor.EMPTY, parsed.color)
    }

    @Test
    fun quotedUnknownIsTransparentBlack() {
        val parsed = DotNetColorParser.parse("'NoSuchColor'")
        assertEquals(expectedArgb("'NoSuchColor'"), parsed.color.argb)
        assertEquals(0, parsed.color.argb)
        assertNull(parsed.unknownName, "带引号的未知色是 .NET 自己写出的形态，不该算脏数据")
    }

    @Test
    fun unknownNameIsTransparentBlackWithWarning() {
        val parsed = DotNetColorParser.parse("NoSuchColor")
        assertEquals(0, parsed.color.argb)
        assertEquals("NoSuchColor", parsed.unknownName)
        assertTrue(parsed.isUnknown)

        val project = LayersCodec.decode(
            """{"Layers":[{"Name":"x","SourceName":"T1","Renderer":{"DefaultSymbol":{"FillColor":"NoSuchColor"}}}]}""",
        )
        val success = project as? LayersDecodeResult.Success
            ?: throw AssertionError("预期解码成功，实际 ${(project as LayersDecodeResult.Failure).error.code}")
        val unknown = success.project.warnings.filterIsInstance<LayersWarning.UnknownColorName>()
        assertEquals(1, unknown.size)
        assertEquals("Renderer.DefaultSymbol.FillColor", unknown.single().field)
        assertEquals("NoSuchColor", unknown.single().raw)
    }

    @Test
    fun hexSixAndEightDigits() {
        assertEquals(0xFF12EDED.toInt(), DotNetColorParser.parse("#12EDED").color.argb)
        assertEquals(0xBB12EDED.toInt(), DotNetColorParser.parse("#BB12EDED").color.argb)
        assertEquals(187, DotNetColorParser.parse("#BB12EDED").color.alpha)
        assertNull(DotNetColorParser.parse("#12EDED").unknownName)
        assertNull(DotNetColorParser.parse("#BB12EDED").unknownName)
    }

    @Test
    fun namedTableHas142Entries() {
        assertEquals(142, NamedColors.size)
        assertTrue("Transparent" in NamedColors)
        assertTrue("RebeccaPurple" in NamedColors)
        assertTrue("Cornsilk" in NamedColors)
        assertEquals(0x00FFFFFF, NamedColors.argbOrNull("transparent"))
        assertEquals(0xFFFFF8DC.toInt(), NamedColors.argbOrNull("cornsilk"))
        assertEquals(0xFF663399.toInt(), NamedColors.argbOrNull("rebeccapurple"))
        assertFalse("NoSuchColor" in NamedColors)
    }

    @Test
    fun whitespaceIsTrimmed() {
        val parsed = DotNetColorParser.parse(" 227, 108, 9 ")
        assertEquals(expectedArgb("227, 108, 9"), parsed.color.argb)
        assertEquals(0xFFE36C09.toInt(), parsed.color.argb)
    }
}
