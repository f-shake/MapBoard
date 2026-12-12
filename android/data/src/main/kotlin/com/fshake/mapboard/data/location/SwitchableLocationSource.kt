package com.fshake.mapboard.data.location

import com.fshake.mapboard.data.di.GmsSource
import com.fshake.mapboard.data.di.LocationManagerSource
import com.fshake.mapboard.domain.model.LocationSample
import com.fshake.mapboard.domain.repo.LocationAvailability
import com.fshake.mapboard.domain.repo.LocationSource
import com.fshake.mapboard.domain.repo.SettingsRepository
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/**
 * 这一次采集到底会用哪条定位实现。
 *
 * 给诊断页用：界面把枚举映射成文案，`:data` 不写界面中文。
 */
enum class LocationBackend {
    /** 设置打开、Play 服务可用：请求交给 GMS。 */
    GOOGLE_FUSED,

    /** 设置关闭（默认）：应用自己的三路 `LocationManager` 注册。 */
    LOCATION_MANAGER,

    /** 设置打开但本机没有可用的 Play 服务：回落 `LocationManager`。 */
    LOCATION_MANAGER_NO_GMS,
}

/**
 * 按设置与可用性选一条定位实现，并把 [LocationSource] 的调用转发过去。
 *
 * 为什么要这一层：开关是用户的出口（关掉＝回到 A9 的行为），设备是否有 Play 服务又不由应用
 * 决定；把两者收在一个薄转发里，记录与蓝点都只认 [LocationSource]，不必各自判断。
 *
 * 选择的时机是**每次收集开始时**（[samples] 内部读一次设置）：记录中改开关不能让同一条轨迹
 * 前段用一个源、后段用另一个源——那会让点密度与精度在轨迹中间突变。
 */
@Singleton
class SwitchableLocationSource @Inject constructor(
    private val settings: SettingsRepository,
    private val gms: GmsAvailability,
    @LocationManagerSource private val locationManager: LocationSource,
    @GmsSource private val fused: LocationSource,
) : LocationSource {

    override fun samples(): Flow<LocationSample> = flow {
        val backend = choose()
        Timber.i(
            "定位采样源：%s（开关=%s，GMS=%s，跳过融合定位至=%d）",
            backend,
            settings.settings.value.useGoogleFusedLocation,
            gms.isAvailable(),
            gmsSkipUntilMillis,
        )
        when (backend) {
            LocationBackend.GOOGLE_FUSED -> emitAll(gmsWithFallback())

            LocationBackend.LOCATION_MANAGER -> {
                if (settings.settings.value.useGoogleFusedLocation && gms.isAvailable()) {
                    Timber.i("融合定位上次没有出点，这段时间直接用系统定位")
                }
                emitAll(locationManager.samples())
            }

            LocationBackend.LOCATION_MANAGER_NO_GMS -> {
                Timber.w("开关要求融合定位，但本机没有可用的 Google Play 服务，回落 LocationManager")
                emitAll(locationManager.samples())
            }
        }
    }

    /**
     * 先试 GMS，[GMS_FIRST_FIX_FALLBACK_MS] 内没有**新鲜**的第一颗点就换成系统定位。
     *
     * 为什么不 merge 两条流：同一个人会被两个源各报一次，蓝点横跳、采点重复。所以这里是
     * “二选一”，只是把选择推迟到“第一颗点到达”或“超时”。
     *
     * 为什么必须判新鲜度：`fused.samples()` 带 `replay = 1`，进程内出过一次点之后，之后每次
     * 订阅都会立刻拿到那颗旧点——把它当“首点”就等于把回退永久关掉（小米14 的病态正是
     * “出过点之后又静默”，见 `GmsFusedLocationSource` 的 90 秒看门狗）。
     *
     * 这条路径的存在理由（2026-12-12 小米14 实测）：打开“使用Google融合定位”后 GMS
     * 在这台国行设备上一直不投递，而开关本身没错——错在把“首选”当成了“唯一”。
     */
    private fun gmsWithFallback(): Flow<LocationSample> = flow {
        val gmsSamples = fused.samples()
        val first = try {
            withTimeoutOrNull(gmsFirstFixTimeoutMillis) {
                gmsSamples.first { isFreshFirstFix(it) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "融合定位取首点失败，回退系统定位")
            null
        }
        if (first == null) {
            // 记下“刚试过、拿不到”：蓝点与记录是两次独立采集，不共享这个判断的话，
            // 后开始的那条会再等一遍 2 秒，还可能和前一条选到不同的源
            gmsSkipUntilMillis = nowMillis() + GMS_SKIP_AFTER_FAILURE_MS
            Timber.w("融合定位 %d 毫秒内没有新点，回退系统定位", gmsFirstFixTimeoutMillis)
            emitAll(locationManager.samples())
            return@flow
        }
        emit(first)
        // 共享流带 replay=1：重新订阅会重放刚才那颗，按时间戳滤掉，别让同一颗点记两次
        emitAll(gmsSamples.filterNot { it.timeUtc == first.timeUtc })
    }

    /**
     * 首点是否够新：重放缓存里的旧点不算“GMS 现在还能出点”。
     *
     * 10 秒：正常 1 秒一颗，10 秒还没新点就说明投递确实停了；时钟回拨（负值）按新鲜处理，
     * 免得因为时间跳变误判成“没有定位”。
     */
    private fun isFreshFirstFix(sample: LocationSample): Boolean {
        val age = Duration.between(sample.timeUtc, Instant.now()).toMillis()
        return age <= GMS_FIRST_FIX_MAX_AGE_MS
    }

    /**
     * GMS 首点等待时间。
     *
     * 2 秒（用户 2026-12-12 定的）：正常设备 1 秒一颗，2 秒足够出首点；再长就是让人对着
     * 空地图干等。`internal var` 只为单测能把等待缩短，运行期不再改。
     */
    internal var gmsFirstFixTimeoutMillis: Long = GMS_FIRST_FIX_FALLBACK_MS

    /** 上一次确认 GMS 拿不到点的时刻（[nowMillis]）；在此之前的新采集直接用系统定位。 */
    @Volatile
    private var gmsSkipUntilMillis: Long = 0L

    /** 单调时钟（毫秒）。用 `nanoTime` 而不是 `SystemClock`：后者在 JVM 单测里是空实现。 */
    private fun nowMillis(): Long = System.nanoTime() / 1_000_000L

    /**
     * 可用性始终由 `LocationManager` 那条路回答。
     *
     * “定位总开关关着”“这台设备没有 provider”是设备事实，与用哪条实现无关：`FusedLocationProviderClient`
     * 在同样条件下一样拿不到点。两处各判一次只会让界面看到两个不同的结论。
     */
    override fun availability(): LocationAvailability = locationManager.availability()

    /** 现在开始采集的话会选哪条实现；诊断页据此显示。 */
    fun describe(): LocationBackend = choose()

    private fun choose(): LocationBackend {
        if (!settings.settings.value.useGoogleFusedLocation) {
            return LocationBackend.LOCATION_MANAGER
        }
        if (!gms.isAvailable()) {
            return LocationBackend.LOCATION_MANAGER_NO_GMS
        }
        // 刚试过、确认拿不到点：短时间内的新采集直接走系统定位，不再各等一遍 2 秒
        if (nowMillis() < gmsSkipUntilMillis) {
            return LocationBackend.LOCATION_MANAGER
        }
        return LocationBackend.GOOGLE_FUSED
    }

    private companion object {
        /** GMS 首点等待：用户 2026-12-12 定的 2 秒。 */
        const val GMS_FIRST_FIX_FALLBACK_MS = 2_000L

        /** 首点最多允许多旧：重放缓存里更旧的点不算“GMS 现在还能出点”。 */
        const val GMS_FIRST_FIX_MAX_AGE_MS = 10_000L

        /** 失败后多久不再尝试 GMS：覆盖“蓝点先采集、记录后开始”这种间隔，5 分钟后再试。 */
        const val GMS_SKIP_AFTER_FAILURE_MS = 5 * 60 * 1000L
    }
}
