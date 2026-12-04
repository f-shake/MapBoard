package com.fshake.mapboard.contract

import com.fshake.mapboard.contract.layers.FeatureRenderingMode
import com.fshake.mapboard.contract.layers.LineMarkerPlacement
import com.fshake.mapboard.contract.layers.StyleEnums
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** 枚举整数表与钳制规则的用例（对齐计划 §4.3）。 */
class StyleEnumsTest {

    @Test
    fun fillStyleTableMatchesEsri() {
        val styles = StyleEnums.simpleFillSymbolStyles
        assertEquals(8, styles.size)
        assertEquals(
            listOf(
                "BackwardDiagonal",
                "Cross",
                "DiagonalCross",
                "ForwardDiagonal",
                "Horizontal",
                "Null",
                "Solid",
                "Vertical",
            ),
            styles,
        )
        assertEquals("Solid", StyleEnums.fillStyleName(6))
        assertNull(StyleEnums.fillStyleName(8))
    }

    @Test
    fun lineStyleTableMatchesEsri() {
        val styles = StyleEnums.simpleLineSymbolStyles
        assertEquals(12, styles.size)
        assertEquals("Dash", styles[0])
        assertEquals("Solid", styles[5])
        assertEquals("ShortDot", styles[11])
        assertEquals("Solid", StyleEnums.lineStyleName(5))
        assertNull(StyleEnums.lineStyleName(12))
    }

    @Test
    fun markerStyleTableMatchesEsri() {
        val styles = StyleEnums.simpleMarkerSymbolStyles
        assertEquals(6, styles.size)
        assertEquals("Circle", styles[0])
        assertEquals("X", styles[5])
        assertEquals("Circle", StyleEnums.markerStyleName(0))
        assertNull(StyleEnums.markerStyleName(6))
    }

    @Test
    fun renderingModeClampsOutOfRange() {
        assertEquals(0, FeatureRenderingMode.clamp(0))
        assertEquals(1, FeatureRenderingMode.clamp(1))
        assertEquals(2, FeatureRenderingMode.clamp(2))
        assertEquals(0, FeatureRenderingMode.clamp(3))
        assertEquals(0, FeatureRenderingMode.clamp(-1))
        assertEquals(0, FeatureRenderingMode.clamp(99))
        assertEquals(1, StyleEnums.clampRenderingMode(1))
        assertEquals(0, StyleEnums.clampRenderingMode(99))
    }

    @Test
    fun arrowMappingMatchesPlacementOffset() {
        assertNull(LineMarkerPlacement.fromArrowValue(0))
        assertEquals(LineMarkerPlacement.BEGIN, LineMarkerPlacement.fromArrowValue(1))
        assertEquals(LineMarkerPlacement.END, LineMarkerPlacement.fromArrowValue(2))
        assertEquals(LineMarkerPlacement.BEGIN_AND_END, LineMarkerPlacement.fromArrowValue(3))
        assertEquals(LineMarkerPlacement.BEGIN_AND_END, LineMarkerPlacement.fromArrowValue(4))
        assertNull(LineMarkerPlacement.fromArrowValue(-1))
        assertEquals(0, LineMarkerPlacement.BEGIN.value)
        assertEquals(2, LineMarkerPlacement.BEGIN_AND_END.value)
        assertNull(StyleEnums.arrowPlacement(-1))
    }
}
