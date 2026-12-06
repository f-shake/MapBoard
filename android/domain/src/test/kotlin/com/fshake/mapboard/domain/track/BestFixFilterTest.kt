package com.fshake.mapboard.domain.track

import com.fshake.mapboard.domain.model.LocationSample
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 蓝点优选流：provider 优先级、精度门限、同刻去重、时间倒退、以及“不许把点全过滤光”的三条兜底。
 */
class BestFixFilterTest {

    private val base = Instant.parse("2026-12-06T02:00:00Z")

    private fun sample(
        seconds: Long,
        provider: String = "gps",
        accuracy: Float? = 5f,
    ): LocationSample = LocationSample(
        latitude = 29.8,
        longitude = 121.5,
        altitudeMeters = null,
        accuracyMeters = accuracy,
        speedMps = null,
        bearingDegrees = null,
        timeUtc = base.plusSeconds(seconds),
        provider = provider,
    )

    @Test
    fun `gps outranks network while it keeps reporting`() {
        val filter = BestFixFilter()

        assertTrue(filter.accept(sample(0, "gps")))
        // GPS 刚送过一颗：紧接着的 network 点被压住
        assertFalse(filter.accept(sample(1, "network", accuracy = 20f)))
        // 同一秒里 GPS 自己也还有效
        assertTrue(filter.accept(sample(2, "gps")))
    }

    @Test
    fun `network wins once gps has been silent past the hold window`() {
        val filter = BestFixFilter()

        assertTrue(filter.accept(sample(0, "gps")))
        // 静默超过 15 秒，network 不再被压住（精度仍够用）
        assertTrue(filter.accept(sample(30, "network", accuracy = 20f)))
    }

    @Test
    fun `coarse fix is dropped while a recent high rank source exists`() {
        val filter = BestFixFilter()

        assertTrue(filter.accept(sample(0, "gps")))
        assertFalse(filter.accept(sample(20, "network", accuracy = 250f)))
        assertTrue(filter.accept(sample(21, "network", accuracy = 30f)))
    }

    @Test
    fun `coarse fix passes when only low rank providers exist`() {
        val filter = BestFixFilter()

        // 平板只有 network、精度 75 米：没有高优先级来源在场，不按精度筛
        assertTrue(filter.accept(sample(0, "network", accuracy = 75f)))
        assertTrue(filter.accept(sample(1, "network", accuracy = 75f)))
    }

    @Test
    fun `coarse fix passes after the high rank source goes stale`() {
        val filter = BestFixFilter()

        assertTrue(filter.accept(sample(0, "gps")))
        // 超过 60 秒没再见到 GPS，就不再拿“GPS 在场”判断精度
        assertTrue(filter.accept(sample(120, "network", accuracy = 300f)))
    }

    @Test
    fun `silence guard lets a fix through instead of freezing the dot`() {
        val filter = BestFixFilter()

        assertTrue(filter.accept(sample(0, "gps")))
        // 连续被压住的 network 点：超过 5 秒沉默后无条件放行一颗
        assertFalse(filter.accept(sample(1, "network", accuracy = 20f)))
        assertFalse(filter.accept(sample(3, "network", accuracy = 20f)))
        assertTrue(filter.accept(sample(8, "network", accuracy = 20f)))
    }

    @Test
    fun `repeated or backwards timestamps are dropped`() {
        val filter = BestFixFilter()

        assertTrue(filter.accept(sample(10, "gps")))
        assertFalse(filter.accept(sample(10, "gps")))
        assertFalse(filter.accept(sample(9, "gps")))
    }

    @Test
    fun `rank order matches provider trust`() {
        assertEquals(BestFixFilter.RANK_GPS, BestFixFilter.rankOf("gps"))
        assertEquals(BestFixFilter.RANK_FUSED, BestFixFilter.rankOf("FUSED"))
        assertEquals(BestFixFilter.RANK_NETWORK, BestFixFilter.rankOf("network"))
        assertEquals(BestFixFilter.RANK_OTHER, BestFixFilter.rankOf("vendor_gps"))
    }

    @Test
    fun `vendor provider is neither preferred nor suppressed`() {
        val filter = BestFixFilter()

        assertTrue(filter.accept(sample(0, "gps")))
        // 厂商自建 provider 不知道质量好坏，不按“劣于 gps”压它
        assertTrue(filter.accept(sample(1, "vendor_gps", accuracy = 40f)))
    }
}
