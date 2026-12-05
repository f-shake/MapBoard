package com.fshake.mapboard.domain.track

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 气压 → 相对高差：同压不动、下降为升、量级正确、坏值一律 null。
 *
 * 量级依据：标准大气下，海平面附近每下降 1 hPa 约上升 8.4 米。
 */
class PressureAltitudeTest {

    @Test
    fun samePressureMeansZeroDelta() {
        assertEquals(0.0, PressureAltitude.deltaMeters(1013.25, 1013.25)!!, 1e-9)
    }

    @Test
    fun oneHectopascalDropIsAboutEightMetersUp() {
        val meters = PressureAltitude.deltaMeters(1012.25, 1013.25)!!

        assertEquals(8.4, meters, 0.3)
    }

    @Test
    fun risingPressureGivesNegativeDelta() {
        val meters = PressureAltitude.deltaMeters(1014.25, 1013.25)!!

        assertTrue(meters < 0.0, "气压升高表示在下降")
        assertEquals(-8.4, meters, 0.3)
    }

    @Test
    fun outOfRangeReadingsAreRejected() {
        assertNull(PressureAltitude.deltaMeters(150.0, 1013.25), "150 hPa 只可能是坏读数")
        assertNull(PressureAltitude.deltaMeters(2000.0, 1013.25))
        assertNull(PressureAltitude.deltaMeters(1013.25, 0.0), "基准为 0 会算出无穷")
        assertNull(PressureAltitude.deltaMeters(Double.NaN, 1013.25))
    }

    @Test
    fun validRangeCoversSummitToDeepLow() {
        assertTrue(PressureAltitude.isValid(337.0), "珠峰顶约 337 hPa")
        assertTrue(PressureAltitude.isValid(1013.25))
        assertTrue(!PressureAltitude.isValid(299.0))
    }
}
