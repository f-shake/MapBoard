package com.fshake.mapboard.domain.track

import com.fshake.mapboard.domain.model.LocationSample
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 蓝点优选流：来源粘滞（同一时刻只认一个来源）、精度门限、同刻去重、时间倒退，
 * 以及“不许把点全过滤光”的三条兜底。
 *
 * 2026-12-12 小米14 的现场是 `gps` 与 `fused` 交替：这台机器的 `fused` 是网络定位
 * （`dumpsys location` 里 `flpProvider=network`，hAcc 25 米），旧版只压 `network` 与
 * “精度差于 100 米的低优先级点”，于是它每一颗都上了蓝点。下面的用例把这条钉死。
 */
class BestFixFilterTest {

    private val base = Instant.parse("2026-12-06T02:00:00Z")

    private fun sample(
        seconds: Long,
        provider: String = "gps",
        accuracy: Float? = 5f,
    ): LocationSample = sampleAt(seconds * 1_000L, provider, accuracy)

    /** 毫秒精度：换源看 15 秒保持窗口、粗精度兜底看 30 秒，边界用例必须能构造“正好差 1 毫秒”。 */
    private fun sampleAt(
        millis: Long,
        provider: String = "gps",
        accuracy: Float? = 5f,
    ): LocationSample = LocationSample(
        latitude = 29.8,
        longitude = 121.5,
        altitudeMeters = null,
        accuracyMeters = accuracy,
        speedMps = null,
        bearingDegrees = null,
        timeUtc = base.plusMillis(millis),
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
    fun `fused does not take turns with gps while gps is reporting`() {
        val filter = BestFixFilter()

        assertTrue(filter.accept(sample(0, "gps", accuracy = 8f)))
        // 小米14 的病态：fused 是网络定位，却顶着“融合”的名字每颗都进蓝点
        assertFalse(filter.accept(sample(1, "fused", accuracy = 25f)))
        assertTrue(filter.accept(sample(2, "gps", accuracy = 8f)))
        assertFalse(filter.accept(sample(3, "fused", accuracy = 43f)))
    }

    @Test
    fun `fused takes over after gps goes silent past the hold window`() {
        val filter = BestFixFilter()

        assertTrue(filter.accept(sample(0, "gps", accuracy = 8f)))
        // gps 断供 20 秒：fused 接手（精度仍够用），不再是“争抢”
        assertTrue(filter.accept(sample(20, "fused", accuracy = 25f)))
        assertTrue(filter.accept(sample(21, "fused", accuracy = 25f)))
    }

    @Test
    fun `fused waits for the whole hold window instead of jumping in during a gps pause`() {
        val filter = BestFixFilter()

        assertTrue(filter.accept(sample(0, "gps", accuracy = 8f)))
        // gps 只是断档（隧道口、楼间）：蓝点宁可停在最后一颗好点上，也不跳到 95 米外的网络定位
        assertFalse(filter.accept(sample(1, "fused", accuracy = 25f)))
        assertFalse(filter.accept(sample(8, "fused", accuracy = 25f)))
        assertFalse(filter.accept(sampleAt(15_000, "fused", accuracy = 25f)))
        // 保持窗口到期才算“前一个来源真的不在了”，这时才换源
        assertTrue(filter.accept(sampleAt(15_001, "fused", accuracy = 25f)))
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
        // 超过 60 秒没再见到高可信度来源，就不再拿“它在场”判断精度
        assertTrue(filter.accept(sample(120, "network", accuracy = 300f)))
    }

    @Test
    fun `first fix of an unknown provider is accepted`() {
        val filter = BestFixFilter()

        // 刚启动：谁都没报过，不按优先级筛，来什么用什么
        assertTrue(filter.accept(sample(0, "vendor_gps", accuracy = 40f)))
    }

    @Test
    fun `unknown provider waits its turn instead of sharing the dot with gps`() {
        val filter = BestFixFilter()

        assertTrue(filter.accept(sample(0, "gps")))
        // gps 在场：厂商自建来源不参与蓝点（旧版的“未知来源不压”让两路一起上榜）
        assertFalse(filter.accept(sample(1, "vendor_gps", accuracy = 40f)))
        // gps 断供：它接手
        assertTrue(filter.accept(sample(20, "vendor_gps", accuracy = 40f)))
    }

    @Test
    fun `injected debug provider outranks gps`() {
        val filter = BestFixFilter(preferredProviders = listOf("mapboard_debug"))

        assertTrue(filter.accept(sample(0, "gps")))
        // 注入器排在 gps 之前：模拟器上蓝点要跟注入的轨迹，不跟那两条的固定错误坐标
        assertTrue(filter.accept(sample(1, "mapboard_debug", accuracy = 8f)))
        assertFalse(filter.accept(sample(2, "gps")))
    }

    @Test
    fun `no provider reporting means anything is accepted`() {
        val filter = BestFixFilter()

        // 全部来源都超出保持窗口：谁来都得接，蓝点不会因为“谁都没在报”被锁死
        assertTrue(filter.accept(sample(0, "network", accuracy = 75f)))
        assertTrue(filter.accept(sample(60, "vendor_gps", accuracy = 40f)))
    }

    @Test
    fun `coarse silence break fires after thirty seconds`() {
        val filter = BestFixFilter()

        assertTrue(filter.accept(sampleAt(0, "gps", accuracy = 8f)))
        // gps 已经出了 15 秒保持窗：network 是当前来源，只剩精度门限还拦着它；
        // 沉默正好 30 秒时仍不放行（判据是“超过 30 秒”）
        assertFalse(filter.accept(sampleAt(30_000, "network", accuracy = 250f)))
        assertTrue(filter.accept(sampleAt(30_001, "network", accuracy = 250f)))
    }

    @Test
    fun `coarse gate lifts exactly after sixty seconds without a high rank fix`() {
        val filter = BestFixFilter()

        assertTrue(filter.accept(sample(0, "gps", accuracy = 8f)))
        // 中间每 20 秒有一颗 network 的好点：把“沉默 30 秒才放行”这条隔离开
        assertTrue(filter.accept(sample(20, "network", accuracy = 20f)))
        assertTrue(filter.accept(sample(40, "network", accuracy = 20f)))
        // 距上次接受 gps 正好 60 秒：仍按“gps 在场”拦掉 250 米的点
        assertFalse(filter.accept(sampleAt(60_000, "network", accuracy = 250f)))
        // 过了 60 秒：不再拿 gps 判断精度
        assertTrue(filter.accept(sampleAt(60_001, "network", accuracy = 250f)))
    }

    @Test
    fun `coarse current source still drives the dot`() {
        val filter = BestFixFilter()

        assertTrue(filter.accept(sample(0, "gps", accuracy = 8f)))
        // 已知取舍：gps 是当前来源，它掉到 400 米也照样驱动蓝点（记录侧不按精度换源的同一口径）
        assertTrue(filter.accept(sample(1, "gps", accuracy = 400f)))
        // 更准的 fused、乃至网络定位都不会让它让位
        assertFalse(filter.accept(sample(2, "fused", accuracy = 20f)))
        assertFalse(filter.accept(sample(3, "network", accuracy = 20f)))
    }

    @Test
    fun `repeated or backwards timestamps are dropped`() {
        val filter = BestFixFilter()

        assertTrue(filter.accept(sample(10, "gps")))
        assertFalse(filter.accept(sample(10, "gps")))
        assertFalse(filter.accept(sample(9, "gps")))
    }
}
