package com.fshake.mapboard.domain.track

import com.fshake.mapboard.domain.model.GeoPoint
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 量算：长度按 haversine 累加，面积按球面多边形。
 *
 * 面积用例拿“赤道附近一个 0.001° 的方块”做基准：0.001° 纬度约 111.19 米，
 * 在赤道附近经度方向同样约 111.19 米，面积约 12,363 平方米。
 */
class MeasureMathTest {

    @Test
    fun pathLengthIsSumOfLegs() {
        val points = listOf(
            GeoPoint(0.0, 0.0),
            GeoPoint(0.001, 0.0),
            GeoPoint(0.002, 0.0),
        )

        val length = MeasureMath.pathLengthMeters(points)

        assertEquals(2 * 111.19, length, 1.0)
    }

    @Test
    fun pathLengthOfSinglePointIsZero() {
        assertEquals(0.0, MeasureMath.pathLengthMeters(listOf(GeoPoint(30.0, 120.0))), 1e-9)
        assertEquals(0.0, MeasureMath.pathLengthMeters(emptyList()), 1e-9)
    }

    @Test
    fun smallSquareNearEquatorHasExpectedArea() {
        val points = listOf(
            GeoPoint(0.0, 0.0),
            GeoPoint(0.0, 0.001),
            GeoPoint(0.001, 0.001),
            GeoPoint(0.001, 0.0),
        )

        val area = MeasureMath.polygonAreaSquareMeters(points)

        // 111.19 m × 111.19 m ≈ 12,363 m²，球面公式与平面近似的差别在千分之一以内
        assertEquals(12_363.0, area, 60.0)
    }

    @Test
    fun areaIsIndependentOfPointOrderAndWinding() {
        val clockwise = listOf(
            GeoPoint(0.0, 0.0),
            GeoPoint(0.001, 0.0),
            GeoPoint(0.001, 0.001),
            GeoPoint(0.0, 0.001),
        )
        val counterClockwise = listOf(
            GeoPoint(0.0, 0.001),
            GeoPoint(0.001, 0.001),
            GeoPoint(0.001, 0.0),
            GeoPoint(0.0, 0.0),
        )

        assertEquals(
            MeasureMath.polygonAreaSquareMeters(clockwise),
            MeasureMath.polygonAreaSquareMeters(counterClockwise),
            0.5,
        )
    }

    @Test
    fun fewerThanThreePointsHaveNoArea() {
        assertEquals(0.0, MeasureMath.polygonAreaSquareMeters(emptyList()), 1e-9)
        assertEquals(0.0, MeasureMath.polygonAreaSquareMeters(listOf(GeoPoint(0.0, 0.0))), 1e-9)
        assertEquals(
            0.0,
            MeasureMath.polygonAreaSquareMeters(listOf(GeoPoint(0.0, 0.0), GeoPoint(0.001, 0.0))),
            1e-9,
        )
    }

    @Test
    fun areaGrowsWithSize() {
        val small = MeasureMath.polygonAreaSquareMeters(
            listOf(
                GeoPoint(30.0, 120.0),
                GeoPoint(30.0, 120.001),
                GeoPoint(30.001, 120.001),
                GeoPoint(30.001, 120.0),
            ),
        )
        val large = MeasureMath.polygonAreaSquareMeters(
            listOf(
                GeoPoint(30.0, 120.0),
                GeoPoint(30.0, 120.002),
                GeoPoint(30.002, 120.002),
                GeoPoint(30.002, 120.0),
            ),
        )

        assertTrue(large > small * 3.5, "边长翻倍，面积应接近四倍：small=$small large=$large")
    }
}
