package com.fshake.mapboard.domain.map

import com.fshake.mapboard.contract.layers.MapViewExtent
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * “全部”缩放的并集计算：坏值要被摘出来，好值要被包住。
 *
 * 这些用例对应 A3-2 的真实现象——某个图层的范围到了万公里量级，
 * 把并集撑成“世界范围”，用户点“全部”后视图直接飞走。
 */
class ExtentUnionTest {

    private fun extent(
        xmin: Double,
        ymin: Double,
        xmax: Double,
        ymax: Double,
        wkid: Int = 102100,
    ) = MapViewExtent(xmin, ymin, xmax, ymax, wkid, 3857)

    @Test
    fun emptyInputHasNoUnion() {
        val result = ExtentUnion.union(emptyList())

        assertNull(result.extent, "没有输入时不该有并集")
        assertTrue(result.dropped.isEmpty())
    }

    @Test
    fun onlyNullsHaveNoUnion() {
        val result = ExtentUnion.union(listOf(null, null))

        assertNull(result.extent)
        assertTrue(result.dropped.isEmpty(), "null 是“没有范围”，不是“坏范围”")
    }

    @Test
    fun singleExtentIsReturnedAsIs() {
        val only = extent(13_520_000.0, 3_490_000.0, 13_540_000.0, 3_500_000.0)

        val result = ExtentUnion.union(listOf(only))

        assertEquals(only, result.extent)
    }

    @Test
    fun unionWrapsEveryInput() {
        val a = extent(100.0, 200.0, 300.0, 400.0)
        val b = extent(-50.0, 250.0, 150.0, 900.0)

        val union = ExtentUnion.union(listOf(a, b)).extent

        assertNotNull(union)
        assertEquals(-50.0, union!!.xmin)
        assertEquals(200.0, union.ymin)
        assertEquals(300.0, union.xmax)
        assertEquals(900.0, union.ymax)
    }

    @Test
    fun resultKeepsSpatialReferenceOfFirstExtent() {
        val union = ExtentUnion.union(listOf(extent(0.0, 0.0, 10.0, 10.0, wkid = 102100))).extent

        assertEquals(102100, union?.wkid)
        assertEquals(3857, union?.latestWkid)
    }

    @Test
    fun nullsBetweenExtentsAreIgnored() {
        val union = ExtentUnion.union(
            listOf(null, extent(0.0, 0.0, 10.0, 10.0), null, extent(5.0, 5.0, 20.0, 20.0)),
        ).extent

        assertEquals(0.0, union?.xmin)
        assertEquals(20.0, union?.xmax)
    }

    @Test
    fun worldSizedExtentIsDropped() {
        // 这正是 A2 阶段四观察到的坏值：整个 Web Mercator 世界
        val world = extent(-20_037_508.0, -20_037_508.0, 20_037_508.0, 20_037_508.0)
        val local = extent(13_520_000.0, 3_490_000.0, 13_540_000.0, 3_500_000.0)

        val result = ExtentUnion.union(listOf(local, world))

        assertEquals(local, result.extent, "坏值不能参与并集")
        assertEquals(listOf(world), result.dropped)
    }

    @Test
    fun reversedBoundsAreDropped() {
        val reversed = extent(300.0, 400.0, 100.0, 200.0)

        val result = ExtentUnion.union(listOf(reversed))

        assertNull(result.extent)
        assertEquals(listOf(reversed), result.dropped)
    }

    @Test
    fun nonFiniteBoundsAreDropped() {
        val nan = extent(Double.NaN, 0.0, 10.0, 10.0)
        val infinite = extent(0.0, 0.0, Double.POSITIVE_INFINITY, 10.0)

        val result = ExtentUnion.union(listOf(nan, infinite))

        assertNull(result.extent)
        assertEquals(2, result.dropped.size)
    }

    @Test
    fun coordinateBeyondWebMercatorIsDropped() {
        val farAway = extent(30_000_000.0, 0.0, 30_000_100.0, 100.0)

        val result = ExtentUnion.union(listOf(farAway))

        assertNull(result.extent)
        assertEquals(1, result.dropped.size)
    }

    @Test
    fun spanJustOverLimitIsDroppedButLimitItselfIsKept() {
        val atLimit = extent(0.0, 0.0, ExtentUnion.MAX_SPAN_METERS, ExtentUnion.MAX_SPAN_METERS)
        val overLimit = extent(0.0, 0.0, ExtentUnion.MAX_SPAN_METERS + 1.0, 100.0)

        assertEquals(atLimit, ExtentUnion.union(listOf(atLimit)).extent)
        assertNull(ExtentUnion.union(listOf(overLimit)).extent)
    }

    @Test
    fun plausibleExtentAcceptsDegeneratePoint() {
        // 只有一个点（或一条线）的图层是合法的：范围为 0 不代表坏值
        val point = extent(13_530_000.0, 3_495_000.0, 13_530_000.0, 3_495_000.0)

        assertTrue(ExtentUnion.isPlausible(point))
        assertEquals(point, ExtentUnion.union(listOf(point)).extent)
    }
}
