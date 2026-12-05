package com.fshake.mapboard.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ThemeTokensTest {
    @Test
    fun primaryIsDeepGreen() {
        assertEquals(Color(0xFF1D8348), MbPalette.Primary)
    }

    @Test
    fun shapeScaleHasFiveSteps() {
        assertEquals(5, MbCorners.all.size)
        assertEquals(5, MbCorners.all.distinct().size)
        assertEquals(listOf(4, 6, 10, 14, 20), MbCorners.all.map { it.value.toInt() })
    }

    @Test
    fun typographyUsesDefaultFontFamily() {
        val roles = listOf(
            MbTypography.headlineSmall,
            MbTypography.titleLarge,
            MbTypography.titleMedium,
            MbTypography.bodyLarge,
            MbTypography.bodyMedium,
            MbTypography.labelMedium,
        )
        for (style in roles) {
            assertNull(style.fontFamily, "不应指定自定义字体：$style")
        }
    }

    /**
     * 暗色下的正文对比度：这是“空状态标题变黑”那次问题的守门测试。
     * 7:1 是 WCAG AAA 的正文标准，比 Material 默认的 4.5:1 更严，给低端屏留余量。
     */
    @Test
    fun darkSchemeKeepsReadableContrast() {
        val scheme = MbDarkColorScheme
        assertTrue(
            contrastRatio(scheme.background, scheme.onBackground) >= 7.0,
            "暗色背景与正文的对比度不足 7:1",
        )
        assertTrue(
            contrastRatio(scheme.surface, scheme.onSurface) >= 7.0,
            "暗色 surface 与正文的对比度不足 7:1",
        )
    }

    /** 容器层必须比背景亮：否则抽屉、对话框在地图上分不出边界。 */
    @Test
    fun darkSchemeContainerLayersAreLighterThanBackground() {
        val scheme = MbDarkColorScheme
        assertEquals(MbDarkSurfaceContainer, scheme.surfaceContainer)
        assertTrue(
            scheme.surfaceContainer.luminance() > scheme.surface.luminance(),
            "surfaceContainer 应比 surface 亮",
        )
        assertTrue(
            scheme.surfaceContainerHigh.luminance() > scheme.surfaceContainer.luminance(),
            "surfaceContainerHigh 应比 surfaceContainer 亮",
        )
    }

    /** 相对亮度对比度，公式同 WCAG 2.x。 */
    private fun contrastRatio(first: Color, second: Color): Double {
        val lighter = maxOf(first.luminance(), second.luminance()) + 0.05
        val darker = minOf(first.luminance(), second.luminance()) + 0.05
        return lighter / darker
    }
}
