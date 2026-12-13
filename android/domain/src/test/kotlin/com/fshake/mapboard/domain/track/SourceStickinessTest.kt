package com.fshake.mapboard.domain.track

import com.fshake.mapboard.domain.model.LocationSample
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 来源粘滞：抢占顺序、保持窗口、未知来源与注入器的位置，以及“谁都没报”时放行。
 */
class SourceStickinessTest {

    private val base = Instant.parse("2026-12-12T14:00:00Z")

    private fun at(seconds: Long) = base.plusSeconds(seconds)

    private fun sample(seconds: Long, provider: String): LocationSample = LocationSample(
        latitude = 29.89,
        longitude = 121.54,
        altitudeMeters = null,
        accuracyMeters = 10f,
        speedMps = null,
        bearingDegrees = null,
        timeUtc = at(seconds),
        provider = provider,
    )

    private fun stickiness(
        holdMillis: Long = SourceStickiness.DEFAULT_HOLD_MS,
        preferred: List<String> = emptyList(),
    ) = SourceStickiness(holdMillis, preferred)

    @Test
    fun `gps wins while it keeps reporting`() {
        val sources = stickiness()

        sources.observe(sample(0, "gps"))
        sources.observe(sample(0, "fused"))
        sources.observe(sample(0, "network"))

        assertEquals("gps", sources.activeProvider(at(0)))
        assertTrue(sources.isActive("gps", at(1)))
        // 名字大小写不敏感：框架给的是小写，注入器与厂商 provider 不保证
        assertTrue(sources.isActive("GPS", at(1)))
        assertFalse(sources.isActive("fused", at(1)))
        assertFalse(sources.isActive("network", at(1)))
    }

    @Test
    fun `fused takes over once gps goes silent past the hold window`() {
        val sources = stickiness()

        sources.observe(sample(0, "gps"))
        sources.observe(sample(20, "fused"))

        assertEquals("fused", sources.activeProvider(at(20)))
        assertTrue(sources.isActive("fused", at(21)))
    }

    @Test
    fun `hold window edge is inclusive`() {
        val sources = stickiness(holdMillis = 15_000L)

        sources.observe(sample(0, "gps"))
        sources.observe(sample(15, "fused"))

        // 正好 15 秒：还算在供数，gps 继续说了算
        assertEquals("gps", sources.activeProvider(at(15)))
    }

    @Test
    fun `default hold window is fifteen seconds`() {
        val sources = stickiness()

        sources.observe(sample(0, "gps"))
        sources.observe(sample(15, "fused"))

        // 默认值固定在这里：改成 12 秒 → 15 秒那步变成 fused；改成 16 秒以上 → 16 秒那步仍是 gps
        assertEquals("gps", sources.activeProvider(at(15)))
        assertEquals("fused", sources.activeProvider(at(16)))
    }

    @Test
    fun `fused outranks network`() {
        val sources = stickiness()

        sources.observe(sample(0, "fused"))
        sources.observe(sample(0, "network"))

        assertEquals("fused", sources.activeProvider(at(0)))
    }

    @Test
    fun `network outranks unknown providers`() {
        val sources = stickiness()

        sources.observe(sample(0, "network"))
        sources.observe(sample(0, "vendor_gnss"))

        assertEquals("network", sources.activeProvider(at(0)))
    }

    @Test
    fun `preferred providers outrank gps`() {
        val sources = stickiness(preferred = listOf("mapboard_debug"))

        sources.observe(sample(0, "gps"))
        sources.observe(sample(0, "mapboard_debug"))

        assertEquals("mapboard_debug", sources.activeProvider(at(0)))
        assertTrue(sources.isActive("mapboard_debug", at(1)))
        assertFalse(sources.isActive("gps", at(1)))
    }

    @Test
    fun `observe alone makes a provider the active one`() {
        val sources = stickiness()

        // 只 observe、不管这颗会不会被下游丢掉：粘滞看的是“还在报”，调用方必须先记账再判精度
        sources.observe(sample(0, "gps"))
        sources.observe(sample(10, "gps"))

        assertEquals("gps", sources.activeProvider(at(10)))
    }

    @Test
    fun `nothing reporting means nothing is outranked`() {
        val sources = stickiness()

        assertNull(sources.activeProvider(at(0)))
        assertTrue(sources.isActive("gps", at(0)))
        assertTrue(sources.isActive("network", at(0)))
    }

    @Test
    fun `reset forgets arrivals`() {
        val sources = stickiness()

        sources.observe(sample(0, "gps"))
        sources.reset()

        assertNull(sources.activeProvider(at(0)))
    }

    @Test
    fun `rank reflects trust and keeps unknown above network`() {
        assertEquals(SourceStickiness.RANK_GPS, SourceStickiness.rankOf("gps"))
        assertEquals(SourceStickiness.RANK_FUSED, SourceStickiness.rankOf("FUSED"))
        assertEquals(SourceStickiness.RANK_NETWORK, SourceStickiness.rankOf("network"))
        assertEquals(SourceStickiness.RANK_OTHER, SourceStickiness.rankOf("vendor_gps"))
        assertTrue(SourceStickiness.RANK_OTHER > SourceStickiness.RANK_NETWORK)
    }
}
