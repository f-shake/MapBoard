package com.fshake.mapboard.domain.track

import com.fshake.mapboard.domain.model.LocationSample
import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 采点策略：首点确认、精度门限、时间单调、漂移剔除、精度自适应位移、停留锚点、跨来源假点。
 */
class TrackPointFilterTest {

    private val base = Instant.parse("2026-12-05T06:00:00Z")

    /** 把“向北多少米”换算成纬度，便于把阈值写成米。 */
    private fun sample(
        metersNorth: Double,
        seconds: Long,
        accuracy: Float? = 5f,
        provider: String = "gps",
    ): LocationSample =
        LocationSample(
            latitude = metersNorth / 111_194.93,
            longitude = 0.0,
            altitudeMeters = null,
            accuracyMeters = accuracy,
            speedMps = null,
            bearingDegrees = null,
            timeUtc = base.plusSeconds(seconds),
            provider = provider,
        )

    /**
     * 让过滤器进入“已开记录”状态：同一来源连续两颗都在动。
     *
     * 第一颗永远只当确认样本（见 [TrackPointFilter] 的说明），所以几乎所有用例都要先过这一步。
     */
    private fun TrackPointFilter.prime() {
        assertFalse(accept(sample(0.0, 0)), "第一颗只作确认，不落库")
        assertTrue(accept(sample(2.8, 2)), "同来源第二颗才开始记录")
    }

    @Test
    fun firstPointNeedsConfirmationFromTheSameProvider() {
        val filter = TrackPointFilter()

        assertFalse(filter.accept(sample(0.0, 0)))
        assertTrue(filter.accept(sample(2.8, 2)))
    }

    @Test
    fun staticProviderNeverStartsSession() {
        val filter = TrackPointFilter()

        // 模拟器上 fused 就是这样：同一个加州点每秒报一次，永远不“动”
        assertFalse(filter.accept(sample(0.0, 0, provider = "fused")))
        assertFalse(filter.accept(sample(0.0, 2, provider = "fused")))
        assertFalse(filter.accept(sample(0.2, 4, provider = "fused")))
    }

    @Test
    fun rejectsSampleWithPoorAccuracy() {
        val filter = TrackPointFilter()
        filter.prime()

        assertFalse(filter.accept(sample(50.0, 4, accuracy = 150f)))
    }

    @Test
    fun rejectsAccuracyAtTheLimit() {
        val filter = TrackPointFilter()
        filter.prime()

        // 100 m 就是“大致位置”的量级，到界即丢；99 m 能收，但门槛会抬到约 30 m
        assertFalse(filter.accept(sample(2.8, 4, accuracy = 100f)))
        assertFalse(filter.accept(sample(20.0, 6, accuracy = 99f)))
        assertTrue(filter.accept(sample(40.0, 8, accuracy = 99f)))
    }

    @Test
    fun rejectsSampleWhoseTimeDoesNotAdvance() {
        val filter = TrackPointFilter()
        filter.prime()

        assertFalse(filter.accept(sample(50.0, 2)))
        assertFalse(filter.accept(sample(50.0, 1)))
    }

    @Test
    fun rejectsImplausibleJumpAndReanchors() {
        val filter = TrackPointFilter()
        filter.prime()

        // 2 秒走 2 公里 = 1000 m/s，只能是坐标跳变：这一颗丢，但锚点要挪过去，
        // 否则下一颗相对旧锚点还是“瞬移”，轨迹会永远停在原地。
        assertFalse(filter.accept(sample(2_000.0, 4)))
        assertTrue(filter.accept(sample(2_003.0, 6)))
    }

    @Test
    fun raisesDistanceThresholdWithAccuracy() {
        val filter = TrackPointFilter()
        filter.prime()

        // 精度 30 m → 门槛 9 m：8 m 不算动，10 m 才算
        assertFalse(filter.accept(sample(2.8 + 8.0, 4, accuracy = 30f)))
        assertTrue(filter.accept(sample(2.8 + 10.0, 6, accuracy = 30f)))
    }

    @Test
    fun keepsWalkingPaceAtTwoSecondCadence() {
        // 设备上实测的坑：精度 5 m、步行 1.4 m/s、2 秒一点 → 一步 2.8 m。
        // 门槛若按 0.6×精度算就是 3 m，慢走的点会被整段丢掉。
        val filter = TrackPointFilter()
        filter.prime()

        assertTrue(filter.accept(sample(5.6, 4)))
        assertTrue(filter.accept(sample(8.4, 6)))
    }

    @Test
    fun dropsCloseAndQuickSample() {
        val filter = TrackPointFilter()
        filter.prime()

        // 1 秒走 3 米：又近又密，停留时就是这么抖的
        assertFalse(filter.accept(sample(5.8, 3)))
    }

    @Test
    fun acceptsOnceEnoughTimePassed() {
        val filter = TrackPointFilter()
        filter.prime()

        assertTrue(filter.accept(sample(7.8, 5)))
    }

    @Test
    fun stationaryAnchorBlocksSmallWander() {
        val filter = TrackPointFilter()
        // 精度 1 m → 门槛 2 m，于是 2.5 m 的来回抖动都会被接受，直到凑够停留窗口。
        // 第一颗只作确认样本，所以给 6 颗让“已接受”的凑够 5 颗。
        listOf(0.0, 2.5, 0.0, 2.5, 0.0, 2.5).forEachIndexed { index, meters ->
            filter.accept(sample(meters, index * 4L, accuracy = 1f))
        }

        // 锚点已建（质心约 1 m 处，半径 5 m）：4 m 的移动仍算“在原地”
        assertFalse(filter.accept(sample(5.0, 24, accuracy = 1f)))
        // 走出 10 m 以上才重新记点
        assertTrue(filter.accept(sample(13.0, 28, accuracy = 1f)))
    }

    @Test
    fun resetForgetsPreviousSample() {
        val filter = TrackPointFilter()
        filter.prime()

        filter.reset()

        assertFalse(filter.accept(sample(0.0, 10)), "reset 之后第一颗又是确认样本")
        assertTrue(filter.accept(sample(2.8, 12)))
    }

    @Test
    fun unknownAccuracyFallsBackToMinimumDistance() {
        val filter = TrackPointFilter()
        assertFalse(filter.accept(sample(0.0, 0, accuracy = null)))
        assertTrue(filter.accept(sample(2.5, 4, accuracy = null)))

        assertFalse(filter.accept(sample(4.0, 8, accuracy = null)))
        assertTrue(filter.accept(sample(5.0, 10, accuracy = null)))
    }

    @Test
    fun farAwayOtherProviderIsRejectedWhileGpsKeepsRecording() {
        val filter = TrackPointFilter()
        // 设备实测的情形：gps 在杭州走，fused 每秒钟报同一个加州点（精度也一样是 5 m）
        filter.prime()

        val farAway = LocationSample(
            latitude = 37.42,
            longitude = -122.08,
            altitudeMeters = null,
            accuracyMeters = 5f,
            speedMps = 0.0,
            bearingDegrees = null,
            timeUtc = base.plusSeconds(4),
            provider = "fused",
        )
        // 一分钟内跳到几千公里外的另一个来源：不是真的移动，不落库，也不该动 gps 的锚点
        assertFalse(filter.accept(farAway))
        assertTrue(filter.accept(sample(5.6, 6, provider = "gps")))
        assertTrue(filter.accept(sample(8.4, 8, provider = "gps")))
    }

    @Test
    fun repeatedFarAwayOtherProviderNeverGetsInEvenAfterMinutes() {
        // 设备实测的坑：注入结束后 gps 不再出点，fused 还在每秒报那个加州点。早先的规则
        // 只管“一分钟内”，于是两分钟后的那颗被收进库里，打开轨迹时缩放直接拉到整个世界。
        val filter = TrackPointFilter()
        filter.prime()
        assertTrue(filter.accept(sample(5.6, 4, provider = "gps")))

        repeat(20) { index ->
            val farAway = LocationSample(
                latitude = 37.42,
                longitude = -122.08,
                altitudeMeters = null,
                accuracyMeters = 5f,
                speedMps = 0.0,
                bearingDegrees = null,
                // 从 1 分钟到 6 分钟，横跨早先那个“时间窗口”
                timeUtc = base.plusSeconds(60L + index * 15L),
                provider = "fused",
            )
            assertFalse(filter.accept(farAway), "第 ${index + 1} 颗跨洲假点都不该落库")
        }
    }

    @Test
    fun slowWalkIsNotMistakenForStandingStill() {
        // 1.2 m/s、2 秒一个点：五个点的包围半径约 4.8 m，落在 5 m 的“停留”范围里，
        // 只看范围就会每五个点吞掉一两颗（模拟轨迹实测：注入 164 点只落库 140 点）。
        val filter = TrackPointFilter()
        filter.prime()

        var meters = 2.8
        repeat(20) {
            meters += 2.4
            assertTrue(
                filter.accept(sample(meters, 4L + it * 2L)),
                "慢走的第 ${it + 1} 颗点不该被判成停留",
            )
        }
    }

    @Test
    fun betterProviderKeepsTheSourceWhileItIsStillReporting() {
        val filter = TrackPointFilter()
        filter.prime()

        // gps 还在供数（同区域换来源只差 2.2 m）：fused 的采样不参与记录。
        // 若这里收下，两个来源会交替落库，每颗点都成了分段起点——里程恒为 0、线也画不出来。
        val fused = filter.offer(sample(4.8, 4, provider = "fused"))

        assertFalse(fused.accepted, "优先来源还活着时，不该让另一个来源插进来")
        assertEquals(RejectReason.INACTIVE_PROVIDER, fused.rejectedBecause)
    }

    @Test
    fun alternatingProvidersDoNotBreakSegmentOnEveryPoint() {
        val filter = TrackPointFilter()
        filter.prime()

        var meters = 2.8
        repeat(10) { index ->
            val second = 4L + index * 2L
            meters += 2.4
            assertFalse(filter.accept(sample(meters, second, provider = "fused")))
            meters += 2.4
            val gps = filter.offer(sample(meters, second + 1, provider = "gps"))
            assertTrue(gps.accepted, "第 ${index + 1} 轮 gps 的点该收下")
            assertFalse(gps.skipDistance, "来源没变就不该跳过距离")
        }
    }

    @Test
    fun providerSwitchAfterHoldIsReportedAsSegmentStart() {
        val filter = TrackPointFilter(providerHoldMs = 5_000L)
        filter.prime()

        // gps 断供 20 秒后 fused 接手：这才是真正的来源切换，要断段
        val handover = filter.offer(sample(10.0, 22, provider = "fused"))

        assertTrue(handover.accepted)
        assertTrue(handover.skipDistance, "断供后换来源要重设距离基准，否则会多算几公里")
    }

    @Test
    fun preferredProviderWinsOverGpsWhileBothAreAlive() {
        // 模拟器的真实情形：gps/fused 一直报同一个加州点、每秒回调，注入器把真实轨迹写进
        // 自定义 provider。没有这条偏好，注入的点会被永久判成 INACTIVE_PROVIDER。
        val filter = TrackPointFilter(preferredProviders = listOf("mapboard_debug"))
        assertFalse(filter.accept(sample(0.0, 0, provider = "mapboard_debug")))
        assertTrue(filter.accept(sample(2.8, 2, provider = "mapboard_debug")))

        // gps 同一时刻也在报：它才是被挤掉的那个
        val gps = filter.offer(sample(0.5, 2, provider = "gps"))
        assertFalse(gps.accepted)
        assertEquals(RejectReason.INACTIVE_PROVIDER, gps.rejectedBecause)
    }

    @Test
    fun coarseGpsKeepsRunningEvenWhenItProducesNoPoints() {
        val filter = TrackPointFilter()
        filter.prime()

        // 粗定位那颗要隔开 15 秒保持窗：否则“gps 还在供数”由前面那颗好点就能证明，
        // 测不出“先 observe 再判精度”这个顺序（复核指出：t=4/t=5 时把 observe 挪到精度之后也照样绿）
        assertEquals(
            RejectReason.INACCURATE,
            filter.offer(sample(400.0, 20, accuracy = 150f)).rejectedBecause,
        )
        // 更准的 fused 不能趁这个空子接手：粘滞看的是“还在报”，不是“报得准”
        val fused = filter.offer(sample(400.0, 21, accuracy = 20f, provider = "fused"))
        assertEquals(RejectReason.INACTIVE_PROVIDER, fused.rejectedBecause)
    }

    @Test
    fun rejectedSamplesCarryTheirReason() {
        val filter = TrackPointFilter()
        filter.prime()

        assertEquals(RejectReason.TOO_CLOSE, filter.offer(sample(3.0, 3)).rejectedBecause)
        assertEquals(
            RejectReason.INACCURATE,
            filter.offer(sample(50.0, 4, accuracy = 150f)).rejectedBecause,
        )
    }

    // ---- 严格档（设置页“只用高精度来源”） ----

    @Test
    fun strictPolicyRejectsNetworkSamples() {
        val filter = TrackPointFilter(sourcePolicy = SourcePolicy.HIGH_ACCURACY_ONLY)

        val first = filter.offer(sample(0.0, 0, provider = "network"))
        val second = filter.offer(sample(30.0, 2, provider = "network"))

        assertFalse(first.accepted)
        assertEquals(RejectReason.LOW_ACCURACY_SOURCE, first.rejectedBecause)
        assertFalse(second.accepted, "network 明明走了 30 米也不能落库")
        assertEquals(RejectReason.LOW_ACCURACY_SOURCE, second.rejectedBecause)
    }

    @Test
    fun strictPolicyAcceptsGpsAndFused() {
        val gps = TrackPointFilter(sourcePolicy = SourcePolicy.HIGH_ACCURACY_ONLY)
        gps.prime()

        val fused = TrackPointFilter(sourcePolicy = SourcePolicy.HIGH_ACCURACY_ONLY)
        assertFalse(fused.accept(sample(0.0, 0, provider = "fused")))
        assertTrue(fused.accept(sample(2.8, 2, provider = "fused")), "fused 属高精度，严格档照收")
    }

    @Test
    fun strictPolicyExemptsDebugInjector() {
        // 模拟器/平板没有 GPS 时，调试注入器是唯一能验记录链路的手段；它是自定义 provider，
        // 名字不在白名单里，只能靠 preferredProviders 豁免
        val filter = TrackPointFilter(
            preferredProviders = listOf("mapboard_debug"),
            sourcePolicy = SourcePolicy.HIGH_ACCURACY_ONLY,
        )
        assertFalse(filter.accept(sample(0.0, 0, provider = "mapboard_debug")))
        assertTrue(filter.accept(sample(2.8, 2, provider = "mapboard_debug")))
    }

    @Test
    fun strictPolicyKeepsNetworkFromTakingOverActiveProvider() {
        val filter = TrackPointFilter(sourcePolicy = SourcePolicy.HIGH_ACCURACY_ONLY)
        filter.prime()

        // network 每秒也在回调（真机上常见）。若它被记进“还活着”的名单，就会按优先级把自己
        // 抬成当前供数来源，把 gps 挤掉——严格档反而更没点。
        val network = filter.offer(sample(500.0, 3, provider = "network"))
        assertEquals(RejectReason.LOW_ACCURACY_SOURCE, network.rejectedBecause)
        assertTrue(filter.offer(sample(5.6, 4)).accepted, "gps 仍然是当前供数来源")
    }

    @Test
    fun networkOnlyDeviceProducesNoPointsInStrictMode() {
        val strict = TrackPointFilter(sourcePolicy = SourcePolicy.HIGH_ACCURACY_ONLY)
        val loose = TrackPointFilter()
        val samples = (0 until 10).map { sample(it * 11.0, it * 2L, provider = "network") }

        assertEquals(0, samples.count { strict.accept(it) }, "严格档下只有 network 时不产点")
        assertTrue(samples.count { loose.accept(it) } > 0, "默认档下 network 照收，作为对照")
    }
}
