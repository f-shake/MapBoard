package com.fshake.mapboard.domain.map

import com.fshake.mapboard.contract.layers.MapViewExtent
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 视点能不能用：坐标系分类、退化判定、可用性。
 *
 * 缺陷背景（2026-12-12 小米14）：工程文件里的视点是一份退化值，恢复后地图停在
 * 零经度零纬度、整屏 “Map data not yet available”；另有视点写在 WGS84 度里被当成米。
 */
class ViewpointRulesTest {

    @Test
    fun `web mercator wkids are recognised`() {
        assertEquals(ViewpointRules.Crs.WEB_MERCATOR, ViewpointRules.crsOf(extent(wkid = 102100)))
        assertEquals(ViewpointRules.Crs.WEB_MERCATOR, ViewpointRules.crsOf(extent(wkid = 3857)))
    }

    @Test
    fun `wgs84 degrees are recognised`() {
        assertEquals(ViewpointRules.Crs.WGS84, ViewpointRules.crsOf(extent(wkid = 4326)))
    }

    @Test
    fun `latest wkid is used when the main one is unknown`() {
        assertEquals(
            ViewpointRules.Crs.WGS84,
            ViewpointRules.crsOf(extent(wkid = 4490, latestWkid = 4326)),
            "主 wkid 认不出时应看 latestWkid，而不是直接判未知",
        )
    }

    @Test
    fun `unknown coordinate system is not guessed`() {
        assertEquals(ViewpointRules.Crs.UNKNOWN, ViewpointRules.crsOf(extent(wkid = 4490)))
    }

    @Test
    fun `zero sized extent is degenerate`() {
        assertTrue(ViewpointRules.isDegenerate(extent(xmin = 0.0, ymin = 0.0, xmax = 0.0, ymax = 0.0)))
    }

    @Test
    fun `sub meter extent is degenerate`() {
        assertTrue(
            ViewpointRules.isDegenerate(extent(xmin = 13_500_000.0, ymin = 3_600_000.0, xmax = 13_500_000.5, ymax = 3_600_000.4)),
            "跨度不到 1 米的范围不是人看过的位置",
        )
    }

    @Test
    fun `reversed and non finite extents are degenerate`() {
        assertTrue(ViewpointRules.isDegenerate(extent(xmin = 10.0, ymin = 10.0, xmax = 5.0, ymax = 20.0)))
        assertTrue(
            ViewpointRules.isDegenerate(
                extent(xmin = Double.NaN, ymin = 0.0, xmax = 1.0, ymax = 1.0),
            ),
        )
    }

    @Test
    fun `a normal street level extent is not degenerate`() {
        assertFalse(
            ViewpointRules.isDegenerate(extent(xmin = 13_500_000.0, ymin = 3_600_000.0, xmax = 13_502_000.0, ymax = 3_602_000.0)),
        )
    }

    @Test
    fun `wgs84 spans are compared in degrees`() {
        // 0.00001 度约 1.1 米：按“1 米”的标准不算退化；若直接拿度数比 1.0 会被误判成退化
        assertFalse(
            ViewpointRules.isDegenerate(
                extent(wkid = 4326, xmin = 121.5, ymin = 29.8, xmax = 121.50001, ymax = 29.80001),
            ),
            "WGS84 视点要按度数折算，不能拿米当阈值",
        )
        assertTrue(
            ViewpointRules.isDegenerate(
                extent(wkid = 4326, xmin = 121.5, ymin = 29.8, xmax = 121.500001, ymax = 29.800001),
            ),
        )
    }

    @Test
    fun `projectable requires a known crs and a real span`() {
        val good = extent(xmin = 13_500_000.0, ymin = 3_600_000.0, xmax = 13_502_000.0, ymax = 3_602_000.0)
        assertTrue(ViewpointRules.isProjectable(good))

        assertFalse(ViewpointRules.isProjectable(extent(wkid = 4490)), "坐标系认不出的不能恢复")
        assertFalse(ViewpointRules.isProjectable(extent(xmin = 0.0, ymin = 0.0, xmax = 0.0, ymax = 0.0)))

        val world = extent(
            xmin = -20_037_508.0,
            ymin = -20_037_508.0,
            xmax = 20_037_508.0,
            ymax = 20_037_508.0,
        )
        assertTrue(
            ViewpointRules.isProjectable(world),
            "世界范围是合法视点：用户可能真的缩到过那里，退出时应当保存、下次恢复（Q1）",
        )
    }

    private fun extent(
        xmin: Double = 13_500_000.0,
        ymin: Double = 3_600_000.0,
        xmax: Double = 13_502_000.0,
        ymax: Double = 3_602_000.0,
        wkid: Int = 102100,
        latestWkid: Int? = null,
    ): MapViewExtent = MapViewExtent(xmin, ymin, xmax, ymax, wkid, latestWkid)
}
