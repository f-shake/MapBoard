package com.fshake.mapboard.data.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import com.fshake.mapboard.domain.model.LocationSample
import com.fshake.mapboard.domain.repo.LocationAvailability
import com.fshake.mapboard.domain.repo.LocationSource
import com.fshake.mapboard.domain.track.ProviderPlan
import com.fshake.mapboard.domain.track.ProviderPlanResult
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import timber.log.Timber

/**
 * 用框架 `LocationManager` 把多个 provider 归一成一条采样流。
 *
 * 为什么是“能用的全注册”而不是挑一个：D91 实测过 fused 在小米平板上注册成功却永不回调，
 * 只信首选 provider 会让整次记录一个点都没有。这里把 `ProviderPlan` 给出的 provider 逐个注册，
 * 谁先回调谁算；某一个 provider 注册失败（权限、机型不支持、参数被拒）只丢它自己。
 *
 * 为什么不在这里判权限：FINE 的授予状态、是否只有“大致位置”、以及跳系统设置，都属于 `:app`
 * 的权限流程；在这里再查一次会让两处口径不一致。本类只接住框架真的抛出来的
 * `SecurityException`：某个 provider 因权限被拒只丢它自己，其余 provider 继续送点。
 * 万一全部 provider 都没注册成功（权限在别处被撤销的极端情况），流会保持打开、暂时没有点，
 * 由上层“未结束会话 / 等待定位”的提示兜住，而不是在这里伪造一个“设备不支持定位”。
 *
 * 每次 [samples] 收集都新建 listener 并在取消时注销自己，不做跨收集的共享状态：
 * 记录结束、界面重建、服务重启都可能重新收集，共享 listener 会让旧收集器的回调残留。
 */
@Singleton
class AndroidLocationSource @Inject constructor(
    @ApplicationContext private val context: Context,
) : LocationSource {

    private val manager: LocationManager? by lazy {
        context.getSystemService(LocationManager::class.java)
    }

    /**
     * 注册全部可用 provider 并持续送点；冷流，取消收集即注销。
     *
     * 定位全关 / 没有 provider 时用 [LocationUnavailableException] 关闭流，让上层能映射成
     * `TrackError.LocationServicesOff` 或 `NoLocationProvider`，而不是给一条永远空着的流。
     */
    @SuppressLint("MissingPermission")
    override fun samples(): Flow<LocationSample> = callbackFlow {
        val providerPlan = plan()
        if (providerPlan !is ProviderPlanResult.Register) {
            close(LocationUnavailableException(providerPlan))
            // callbackFlow 必须走到 awaitClose；流已经因 close 结束，这里立即返回。
            awaitClose { }
            return@callbackFlow
        }
        val listener = SampleListener { sample -> trySend(sample) }
        val registered = mutableListOf<String>()
        providerPlan.providers.forEach { provider ->
            try {
                // 传主线程 Looper：部分厂商 ROM 在无 Looper 的线程上注册会直接抛
                // IllegalArgumentException，而回调落主线程也省掉一次线程切换。
                manager?.requestLocationUpdates(
                    provider,
                    UPDATE_INTERVAL_MS,
                    MIN_UPDATE_DISTANCE_M,
                    listener,
                    Looper.getMainLooper(),
                )
                registered += provider
            } catch (e: SecurityException) {
                // 权限在 :app 判定；这里只记下来，让其余 provider 继续工作
                Timber.w(e, "定位 provider %s 注册失败（权限不足）", provider)
            } catch (e: IllegalArgumentException) {
                // provider 列表是刚查出来的，仍可能因厂商 ROM 不支持而拒收
                Timber.w(e, "定位 provider %s 注册失败（参数不被接受或 provider 不存在）", provider)
            }
        }
        awaitClose {
            // 同一个 listener 实例对每个已注册 provider 注销；逐个兜住，避免一个异常
            // 让后面的 provider 继续送点（收集器已取消，送了也是白耗电）
            registered.forEach { provider ->
                try {
                    manager?.removeUpdates(listener)
                } catch (e: Exception) {
                    // 注销失败不影响正确性（流已经结束），但要留痕：残留注册会持续耗电
                    Timber.w(e, "定位 provider %s 注销失败", provider)
                }
            }
        }
    }
        // callbackFlow 默认缓冲满时**丢最新**（trySend 返回失败），而且丢了多少完全看不出来。
        // 多来源同时上报 + 采点协程在写库上卡顿时，丢最新的会让位置停在过去；这里明确改成丢最旧。
        .buffer(capacity = SAMPLE_BUFFER, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /**
     * 一次性查询可用性，不订阅。
     *
     * 与 [samples] 共用 [ProviderPlan]，保证“界面说可用”和“流真的注册了哪些”口径一致；
     * 系统服务都取不到时返回 [LocationAvailability.Unknown]，交给上层放行而不是误报没定位。
     */
    override fun availability(): LocationAvailability {
        if (manager == null) {
            return LocationAvailability.Unknown
        }
        return when (val result = plan()) {
            is ProviderPlanResult.Register -> LocationAvailability.Available(result.providers)
            ProviderPlanResult.AllDisabled -> LocationAvailability.AllDisabled
            ProviderPlanResult.NoProvider -> LocationAvailability.NoProvider
        }
    }

    /** 把 `LocationManager` 的查询结果喂给纯函数 [ProviderPlan]；查询失败按“没有 provider”算。 */
    private fun plan(): ProviderPlanResult {
        val locationManager = manager ?: return ProviderPlanResult.NoProvider
        val available = runCatching { locationManager.allProviders.orEmpty() }
            .getOrElse { emptyList() }
        return ProviderPlan.plan(available.toSet()) { provider ->
            runCatching { locationManager.isProviderEnabled(provider) }.getOrDefault(false)
        }
    }

    private class SampleListener(
        private val onSample: (LocationSample) -> Unit,
    ) : LocationListener {

        override fun onLocationChanged(location: Location) {
            // trySend 不阻塞回调线程。缓冲满时丢**最旧**的采样（下面的 buffer 用 DROP_OLDEST）：
            // 采点协程如果在数据库上卡了一下，我们要的是“最新位置”，丢最新的会让蓝点停在过去。
            onSample(location.toSample())
        }

        // API 29 起废弃，但 minSdk 28 的框架仍会调用；不实现会在旧设备上抛 AbstractMethodError
        @Suppress("DEPRECATION")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

        override fun onProviderEnabled(provider: String) = Unit

        override fun onProviderDisabled(provider: String) = Unit
    }

    private companion object {
        /** 1 秒一次：比采点下限（2 秒）密，留给过滤策略决定是否落库。 */
        const val UPDATE_INTERVAL_MS = 1_000L

        /** 不设位移门限：静止时也要能拿到采样喂蓝点，落不落库交给 `TrackPointFilter`。 */
        const val MIN_UPDATE_DISTANCE_M = 0f

        /** 采样缓冲槽数：约 1 分钟的 1 Hz 采样，够采点协程在写库上卡一下而不丢位置。 */
        const val SAMPLE_BUFFER = 64
    }
}

/**
 * 定位不可用：[reason] 保留 [ProviderPlan] 的原始结论，便于上层区分“关了”和“没有”。
 *
 * 只在本模块内使用（`TrackRepositoryImpl` 捕获它），所以是 `internal`：
 * 界面层看到的是映射后的 `TrackError`，不应该依赖定位框架的异常类型。
 */
internal class LocationUnavailableException(
    val reason: ProviderPlanResult,
) : Exception("location unavailable: $reason")

/** 框架定位 → 领域采样。时间统一转 UTC；缺项一律 null，不拿 0 冒充“有值”。 */
private fun Location.toSample(): LocationSample = LocationSample(
    latitude = latitude,
    longitude = longitude,
    altitudeMeters = if (hasAltitude()) altitude else null,
    accuracyMeters = if (hasAccuracy()) accuracy else null,
    speedMps = if (hasSpeed()) speed.toDouble() else null,
    bearingDegrees = if (hasBearing()) bearing.toDouble() else null,
    timeUtc = Instant.ofEpochMilli(time),
    provider = provider.orEmpty(),
)
