package com.fshake.mapboard.data.location

import com.fshake.mapboard.data.di.GmsSource
import com.fshake.mapboard.data.di.LocationManagerSource
import com.fshake.mapboard.domain.model.LocationSample
import com.fshake.mapboard.domain.repo.LocationAvailability
import com.fshake.mapboard.domain.repo.LocationSource
import com.fshake.mapboard.domain.repo.SettingsRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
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
            "定位采样源：%s（开关=%s，GMS=%s）",
            backend,
            settings.settings.value.useGoogleFusedLocation,
            gms.isAvailable(),
        )
        if (backend == LocationBackend.LOCATION_MANAGER_NO_GMS) {
            Timber.w("开关要求融合定位，但本机没有可用的 Google Play 服务，回落 LocationManager")
        }
        emitAll(sourceOf(backend).samples())
    }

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
        return if (gms.isAvailable()) LocationBackend.GOOGLE_FUSED else LocationBackend.LOCATION_MANAGER_NO_GMS
    }

    private fun sourceOf(backend: LocationBackend): LocationSource =
        if (backend == LocationBackend.GOOGLE_FUSED) fused else locationManager
}
