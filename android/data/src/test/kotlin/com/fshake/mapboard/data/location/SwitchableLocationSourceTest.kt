package com.fshake.mapboard.data.location

import com.fshake.mapboard.domain.model.LocationSample
import com.fshake.mapboard.domain.model.MapSettings
import com.fshake.mapboard.domain.repo.LocationAvailability
import com.fshake.mapboard.domain.repo.LocationSource
import com.fshake.mapboard.domain.repo.SettingsRepository
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 选源路由：开关 × 可用性的四种组合，以及“一次采集只选一次”。
 *
 * 真实现（GMS/`LocationManager`）都换成假源：这条测试要证明的是“什么时候选谁”，
 * 不是“GMS 能不能拿到点”——后者只能上真机验。
 */
class SwitchableLocationSourceTest {

    private class FakeSettings(initial: MapSettings) : SettingsRepository {
        private val mutable = MutableStateFlow(initial)
        override val settings: StateFlow<MapSettings> = mutable
        override suspend fun load() = Unit
        override suspend fun update(transform: (MapSettings) -> MapSettings) {
            mutable.value = transform(mutable.value)
        }

        fun set(next: MapSettings) {
            mutable.value = next
        }
    }

    private class FakeAvailability(private val available: Boolean) : GmsAvailability {
        override fun isAvailable(): Boolean = available
    }

    private class FakeSource(private val label: String) : LocationSource {
        val emitted = MutableSharedFlow<LocationSample>(replay = 1, extraBufferCapacity = 8)

        /** 被订阅过几次：用来证明“没选中的那条实现一次都没被碰过”。 */
        var collections = 0
            private set

        override fun samples(): Flow<LocationSample> = emitted.onStart { collections += 1 }

        override fun availability(): LocationAvailability = LocationAvailability.Available(listOf(label))

        suspend fun emit(sample: LocationSample) {
            emitted.emit(sample)
        }
    }

    /** 采样时间的基准：凡是要进“首点新鲜度”判定的样例都得贴近日前，否则算过期重放。 */
    private val baseTime: Instant = Instant.now()

    private fun sample(provider: String, seconds: Long = 0): LocationSample = LocationSample(
        latitude = 29.885,
        longitude = 121.548,
        altitudeMeters = 12.0,
        accuracyMeters = 5f,
        speedMps = 1.2,
        bearingDegrees = 90.0,
        timeUtc = baseTime.plusSeconds(seconds),
        provider = provider,
        verticalAccuracyMeters = null,
    )

    private fun subject(
        settings: FakeSettings,
        available: Boolean,
        locationManager: FakeSource,
        gms: FakeSource,
    ) = SwitchableLocationSource(settings, FakeAvailability(available), locationManager, gms)

    @Test
    fun `switch off keeps the location manager path`() = runBlocking {
        val settings = FakeSettings(MapSettings(useGoogleFusedLocation = false))
        val locationManager = FakeSource("lm")
        val gms = FakeSource("gms")
        val source = subject(settings, available = true, locationManager = locationManager, gms = gms)
        locationManager.emit(sample("lm", 1))

        assertEquals("lm", source.samples().first().provider, "关着开关不能偷偷走 GMS")
        assertEquals(LocationBackend.LOCATION_MANAGER, source.describe())
        assertEquals(0, gms.collections, "关着开关时 GMS 实现一次都不该被订阅")
    }

    @Test
    fun `switch on with play services uses gms`() = runBlocking {
        val settings = FakeSettings(MapSettings(useGoogleFusedLocation = true))
        val locationManager = FakeSource("lm")
        val gms = FakeSource("gms")
        val source = subject(settings, available = true, locationManager = locationManager, gms = gms)
        gms.emit(sample("fused", 1))

        assertEquals("fused", source.samples().first().provider)
        assertEquals(LocationBackend.GOOGLE_FUSED, source.describe())
        assertEquals(0, locationManager.collections, "选了 GMS 就不该再注册三路监听")
    }

    @Test
    fun `switch on without play services falls back to location manager`() = runBlocking {
        val settings = FakeSettings(MapSettings(useGoogleFusedLocation = true))
        val locationManager = FakeSource("lm")
        val gms = FakeSource("gms")
        val source = subject(settings, available = false, locationManager = locationManager, gms = gms)
        locationManager.emit(sample("lm", 1))

        assertEquals("lm", source.samples().first().provider, "没有 Play 服务必须回落，不能一条空流")
        assertEquals(LocationBackend.LOCATION_MANAGER_NO_GMS, source.describe())
        assertEquals(0, gms.collections)
    }

    @Test
    fun `backend is chosen once per collection`() = runBlocking {
        val settings = FakeSettings(MapSettings(useGoogleFusedLocation = false))
        val locationManager = FakeSource("lm")
        val gms = FakeSource("gms")
        val source = subject(settings, available = true, locationManager = locationManager, gms = gms)
        locationManager.emit(sample("lm", 1))

        val providers = mutableListOf<String>()
        val collectJob = launch(Dispatchers.Unconfined) {
            source.samples().take(2).collect { providers += it.provider }
        }
        assertEquals(listOf("lm"), providers)

        // 记录中改开关：本次采集已经选好实现，后面的点仍来自同一源
        settings.set(MapSettings(useGoogleFusedLocation = true))
        locationManager.emit(sample("lm", 2))
        collectJob.join()

        assertEquals(listOf("lm", "lm"), providers, "同一批采集不能中途换源")
        assertEquals(0, gms.collections)
    }

    @Test
    fun `gms silence falls back to the system source`() = runBlocking {
        val settings = FakeSettings(MapSettings(useGoogleFusedLocation = true))
        val locationManager = FakeSource("lm")
        val gms = FakeSource("gms")
        val source = subject(settings, available = true, locationManager = locationManager, gms = gms)
        source.gmsFirstFixTimeoutMillis = 150

        locationManager.emit(sample("lm", 5))

        // 外层超时是失败上限：回退逻辑一旦坏掉，测试必须失败，而不是把测试任务挂死
        val provider = withTimeout(5_000) { source.samples().first().provider }
        assertEquals("lm", provider, "GMS 一直不出点时必须回退系统定位，否则蓝点与记录都是空的")
        assertEquals(1, gms.collections, "回退前要真的试过 GMS")
        assertEquals(1, locationManager.collections)
    }

    @Test
    fun `a replayed old gms sample does not count as a first fix`() = runBlocking {
        val settings = FakeSettings(MapSettings(useGoogleFusedLocation = true))
        val locationManager = FakeSource("lm")
        val gms = FakeSource("gms")
        val source = subject(settings, available = true, locationManager = locationManager, gms = gms)
        source.gmsFirstFixTimeoutMillis = 150
        // 共享流 replay=1：进程内出过点之后，每次订阅都会立刻重放这一颗
        gms.emit(sample("fused", seconds = -3_600))
        locationManager.emit(sample("lm", 1))

        val provider = withTimeout(5_000) { source.samples().first().provider }

        assertEquals(
            "lm",
            provider,
            "重放的旧点不是“现在还能出点”：拿它当首点会把回退永久关掉",
        )
    }

    @Test
    fun `a failed gms probe is not retried immediately`() = runBlocking {
        val settings = FakeSettings(MapSettings(useGoogleFusedLocation = true))
        val locationManager = FakeSource("lm")
        val gms = FakeSource("gms")
        val source = subject(settings, available = true, locationManager = locationManager, gms = gms)
        source.gmsFirstFixTimeoutMillis = 100
        locationManager.emit(sample("lm", 1))

        withTimeout(5_000) { source.samples().first() }
        assertEquals(1, gms.collections)

        // 蓝点与记录是两次独立采集：第二次不该再等一遍 GMS，也不该选到不同的源
        withTimeout(5_000) { source.samples().first() }
        assertEquals(1, gms.collections, "刚确认 GMS 拿不到点，短时间内的新采集应直接用系统定位")
        assertEquals(LocationBackend.LOCATION_MANAGER, source.describe())
    }

    @Test
    fun `the first gms sample is not delivered twice`() = runBlocking {
        val settings = FakeSettings(MapSettings(useGoogleFusedLocation = true))
        val locationManager = FakeSource("lm")
        val gms = FakeSource("gms")
        val source = subject(settings, available = true, locationManager = locationManager, gms = gms)
        source.gmsFirstFixTimeoutMillis = 1_000
        val first = sample("fused", 1)
        gms.emit(first)

        val times = mutableListOf<Instant>()
        val collectJob = launch(Dispatchers.Unconfined) {
            source.samples().take(3).collect { times += it.timeUtc }
        }
        gms.emit(sample("fused", 2))
        gms.emit(sample("fused", 3))
        collectJob.join()

        assertEquals(
            listOf(first.timeUtc, baseTime.plusSeconds(2), baseTime.plusSeconds(3)),
            times,
            "共享流 replay=1 会重放首点，必须按时间戳滤掉，否则同一颗点会被记两次",
        )
    }

    @Test
    fun `availability always comes from the system path`() = runBlocking {
        val settings = FakeSettings(MapSettings(useGoogleFusedLocation = true))
        val locationManager = FakeSource("lm")
        val gms = FakeSource("gms")
        val source = subject(settings, available = true, locationManager = locationManager, gms = gms)

        // 用 GMS 时也照实回答系统侧状态：定位总开关关着时 GMS 一样拿不到点
        val availability = source.availability()
        assertTrue(availability is LocationAvailability.Available)
        assertEquals(listOf("lm"), (availability as LocationAvailability.Available).providers)
    }
}
