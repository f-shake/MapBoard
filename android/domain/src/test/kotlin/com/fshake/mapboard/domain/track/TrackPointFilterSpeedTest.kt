package com.fshake.mapboard.domain.track

import com.fshake.mapboard.domain.model.LocationSample
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 跳变判据的三种真实场景（2026-12-06 用一份真实轨迹复盘出来的）。
 *
 * 背景：以前用固定上限 `maxPlausibleSpeedMps = 40 m/s` 判“坐标跳变”。用户会坐飞机记录轨迹
 * （巡航 250 m/s），这个上限会让每一颗点都被当成跳变丢掉；而对“骑电瓶车时突然跳 151 m”的
 * 坏点又太松（37.8 m/s < 40）。同一根尺子量不了这两种场景，所以改成拿芯片速度做佐证。
 */
class TrackPointFilterSpeedTest {

    private val base = Instant.parse("2026-12-06T06:00:00Z")

    /** 按“正北方向挪多少米”造采样，便于把距离写成米。 */
    private fun sample(
        metersNorth: Double,
        seconds: Long,
        speedMps: Double? = null,
        accuracy: Float? = 5f,
    ): LocationSample = LocationSample(
        latitude = metersNorth / 111_194.93,
        longitude = 0.0,
        altitudeMeters = null,
        accuracyMeters = accuracy,
        speedMps = speedMps,
        bearingDegrees = null,
        timeUtc = base.plusSeconds(seconds),
        provider = "gps",
    )

    /** 进入“已开记录”状态：第一颗只作确认，第二颗才开始记录。 */
    private fun TrackPointFilter.prime() {
        assertFalse(offer(sample(0.0, 0, speedMps = 1.4)).accepted)
        assertTrue(offer(sample(2.8, 2, speedMps = 1.4)).accepted)
    }

    @Test
    fun `plane cruise keeps every point and never breaks the line`() {
        val filter = TrackPointFilter().apply { prime() }

        // 250 m/s（900 km/h）巡航：每 2 秒挪 500 m，芯片速度与位移一致
        var north = 2.8
        for (step in 1..30) {
            north += 500.0
            val decision = filter.offer(sample(north, 2L + step * 2, speedMps = 250.0, accuracy = 10f))

            assertTrue(decision.accepted, "飞机上第 $step 颗点必须落库")
            assertFalse(decision.breakLine, "飞机上不该因为“飞得快”就断段")
            assertFalse(decision.skipDistance, "飞机上的位移是真实里程，不该被跳过")
        }
    }

    @Test
    fun `bike ride with a bad fix that reports zero speed is rejected`() {
        val filter = TrackPointFilter().apply { prime() }

        // 骑车：先正常走几颗（约 6 m/s）
        var north = 2.8
        for (step in 1..3) {
            north += 12.0
            assertTrue(filter.offer(sample(north, 2L + step * 2, speedMps = 6.0)).accepted)
        }

        // 进地铁站口的坏点：4 秒跳 151 m（隐含 37.8 m/s），精度 38 m，芯片速度报 0
        val bad = filter.offer(sample(north + 151.0, 8 + 4, speedMps = 0.0, accuracy = 38f))
        assertFalse(bad.accepted, "位移暗示 131 km/h 而芯片报 0：这就是坏点")
        assertTrue(
            bad.rejectedBecause == RejectReason.IMPLAUSIBLE_SPEED,
            "要按“隐含速度不可信”丢掉，而不是别的理由，实际 ${bad.rejectedBecause}",
        )

        // 丢完之后下一颗正常点照旧收下（锚点已经挪过去）
        assertTrue(filter.offer(sample(north + 154.0, 20, speedMps = 6.0)).accepted)
    }

    @Test
    fun `long jump without chip speed is still accepted and only breaks the line`() {
        val filter = TrackPointFilter().apply { prime() }

        // 隧道出口：58 秒挪 2 km（34 m/s），采样里没有速度字段。
        // 这是真实位置变化，必须收下，但要在图上断线（交给远跳规则）
        val decision = filter.offer(sample(2_000.0, 60))

        assertTrue(decision.accepted, "没有速度佐证时，不能因为“跳得远”就丢掉真实的位置变化")
        assertTrue(decision.breakLine, "2 km 的跳变必须断线，否则图上会出现一条假直线")
        assertTrue(decision.skipDistance, "这一跳不该算进里程")
    }

    @Test
    fun `stationary tick requires decent accuracy`() {
        val filter = TrackPointFilter().apply { prime() }

        // 坐着不动、60 秒该补一颗：精度 10 m 时补，精度 60 m 时不补（否则会攒出假路径）
        assertFalse(filter.offer(sample(2.8, 30, accuracy = 60f)).accepted)
        assertTrue(filter.offer(sample(2.8, 62, accuracy = 10f)).accepted)
    }
}
