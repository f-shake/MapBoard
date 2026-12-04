package com.fshake.mapboard.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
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
            assertNull(style.fontFamily as FontFamily?, "不应指定自定义字体：$style")
        }
    }
}
