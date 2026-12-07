package com.fshake.mapboard.data.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import com.fshake.mapboard.domain.model.LocationSample
import com.fshake.mapboard.domain.repo.LocationAvailability
import com.fshake.mapboard.domain.repo.LocationSource
import com.fshake.mapboard.domain.track.ProviderPlan
import com.fshake.mapboard.domain.track.ProviderPlanResult
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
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
 * 万一全部 provider 都没注册成功（权限在别处被撤销的极端情况），流一开始没有点；首点耐心
 * （[FIRST_FIX_GRACE_MS]）过后看门狗会重订阅一次，仍没有点就按同样节拍继续等，
 * 由上层“未结束会话 / 等待定位”的提示兜住，而不是在这里伪造一个“设备不支持定位”。
 *
 * 为什么要一个“多久没采样就重建注册”的看门狗：系统可能**悄悄**把注册摘掉（小米锁屏后
 * 实测如此），而 `LocationManager` 不会通知监听器。没有它，应用会一直等一条已经死掉的流。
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
    private fun rawSamples(): Flow<LocationSample> = callbackFlow {
        val providerPlan = plan()
        if (providerPlan !is ProviderPlanResult.Register) {
            close(LocationUnavailableException(providerPlan))
            // callbackFlow 必须走到 awaitClose；流已经因 close 结束，这里立即返回。
            awaitClose { }
            return@callbackFlow
        }
        // 最近一次收到采样的时刻（单调时钟）：看门狗靠它判断“注册还在不在”。
        // 用 elapsedRealtime 而不是墙钟——用户改系统时间不该影响这个判断。
        val lastArrivalAt = AtomicLong(SystemClock.elapsedRealtime())
        // 这次注册有没有供过点。首点之前分不清“还在搜星”与“注册被摘”：GPS 首次定位
        // 本来就可能要一分钟以上，一律当陈旧处理会把正在进行的捕获整段丢掉（复核指出）。
        val sawSample = AtomicBoolean(false)
        val listener = SampleListener { sample ->
            sawSample.set(true)
            lastArrivalAt.set(SystemClock.elapsedRealtime())
            trySend(sample)
        }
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
        // 看门狗：小米这类 ROM 会在锁屏后把应用的定位注册整组摘掉（SSRU 的资源预算），
        // 而 LocationManager 不会通知监听器“你已经被移除了”——唯一的线索是“多久没见过点”。
        // 到点后主动结束这条流，retryWhen 重新订阅，等价于重新 requestLocationUpdates。
        val watchdog = launch {
            while (isActive) {
                delay(STALE_WATCHDOG_CHECK_MS)
                // 两档阈值：首点之前给足耐心（FIRST_FIX_GRACE_MS，覆盖冷启动与弱信号），
                // 供过点之后按 STALE_TIMEOUT_MS 判——那时“忽然静下来”才真的像注册被摘。
                val timeout = if (sawSample.get()) STALE_TIMEOUT_MS else FIRST_FIX_GRACE_MS
                val silentFor = SystemClock.elapsedRealtime() - lastArrivalAt.get()
                if (silentFor >= timeout) {
                    Timber.w("定位 %d 秒没有采样，重建注册", silentFor / 1000)
                    close(LocationStaleException(silentFor))
                    return@launch
                }
            }
        }
        awaitClose {
            watchdog.cancel()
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
     * 采样共享：记录协程与蓝点桥共用这一条上游流，每个 provider 只注册一份监听。
     *
     * 为什么要共享：A4 时 `samples()` 是冷流，`TrackRepositoryImpl` 与 `LocationDisplayBridge`
     * 各收集一次，等于同一个 provider 被注册两遍（同一条 GPS 数据被处理两次，注销也两份）。
     * 设备日志里 `requestLocationUpdates` 出现两次就是它。
     *
     * 参数：
     * - `replay = 1`：蓝点桥晚订阅时立刻拿到最后一颗，不用等下一个回调；
     * - `WhileSubscribed(5s)`：记录停止、蓝点也停之后 5 秒才注销 provider——两者都不用时
     *   不该常驻耗电，但短暂切换（例如停止后马上又打开面板）不必重新握手。
     *
     * **上游不可用时不能让热流结束**：`shareIn` 的上游只要结束一次（无论正常返回还是失败），
     * 这个热流就永久停了——之后定位重新打开也不会再注册（热流不重试），等于“关一次定位就
     * 再也记不了”。所以定位不可用在这里转成**有限退避后的重新订阅**，而不是收成正常结束：
     * 订阅者还在时按 1→30 秒退避重试，订阅者走了 `WhileSubscribed` 会把整条链取消。
     */
    private val shareScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val sharedSamples: Flow<LocationSample> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        rawSamples()
            .retryWhen { error, attempt ->
                when (error) {
                    is LocationUnavailableException -> {
                        val wait = retryDelayMillis(attempt)
                        Timber.i("定位不可用（%s），%d 毫秒后重试", error.reason, wait)
                        delay(wait)
                        true
                    }
                    // 陈旧不是“这台设备没定位”，而是注册被系统摘了（小米的 SSRU 会在锁屏后
                    // 整组移除）。重新订阅就等于重新 requestLocationUpdates，立刻做即可，
                    // 等退避只会把断档拖到分钟级。
                    is LocationStaleException -> {
                        Timber.i(
                            "定位 %d 秒没有采样，重新注册（第 %d 次）",
                            error.silentForMillis / 1000,
                            attempt + 1,
                        )
                        delay(STALE_RETRY_DELAY_MS)
                        true
                    }
                    else -> false
                }
            }
            .shareIn(
                scope = shareScope,
                started = SharingStarted.WhileSubscribed(stopTimeoutMillis = SHARE_STOP_TIMEOUT_MS),
                replay = 1,
            )
    }

    override fun samples(): Flow<LocationSample> = sharedSamples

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

    /** 指数退避：1s、2s、4s、8s、16s、30s、30s……（`attempt` 从 0 起）。 */
    private fun retryDelayMillis(attempt: Long): Long {
        val shift = attempt.coerceAtMost(5L).toInt()
        return minOf(RETRY_BASE_MS shl shift, RETRY_MAX_MS)
    }

    private companion object {
        /** 1 秒一次：比采点下限（2 秒）密，留给过滤策略决定是否落库。 */
        const val UPDATE_INTERVAL_MS = 1_000L

        /** 不设位移门限：静止时也要能拿到采样喂蓝点，落不落库交给 `TrackPointFilter`。 */
        const val MIN_UPDATE_DISTANCE_M = 0f

        /** 采样缓冲槽数：约 1 分钟的 1 Hz 采样，够采点协程在写库上卡一下而不丢位置。 */
        const val SAMPLE_BUFFER = 64

        /** 订阅者全部消失后多久注销 provider：够覆盖“停记录→立刻重开”这种瞬时切换。 */
        const val SHARE_STOP_TIMEOUT_MS = 5_000L

        /** 定位不可用时的重试间隔起点；每次失败翻倍，封顶 [RETRY_MAX_MS]。 */
        const val RETRY_BASE_MS = 1_000L

        /** 重试间隔上限：用户开着蓝点在设置里慢慢开定位，也不该每秒醒一次。 */
        const val RETRY_MAX_MS = 30_000L

        /** 陈旧看门狗的检查节拍。 */
        const val STALE_WATCHDOG_CHECK_MS = 10_000L

        /**
         * 多久没有任何采样就判定“注册已经不在”。
         *
         * 120 秒按“已经供过点之后的忽然沉默”定的：正常 1 秒一颗，两分钟一颗都没有只能是
         * 注册不在了。首点之前不用它，见 [FIRST_FIX_GRACE_MS]。
         */
        const val STALE_TIMEOUT_MS = 120_000L

        /**
         * 首点之前的耐心上限：过了它仍一颗点都没有，才重建一次注册。
         *
         * 为什么比 [STALE_TIMEOUT_MS] 长得多：GPS 冷启动、地下车库、室内靠窗都可能要
         * 一两分钟才出首点，这时拆掉注册等于把正在进行的捕获丢掉。300 秒之后再没有任何
         * 动静，就当作“注册从一开始就被系统摘了”（小米锁屏实测就是这种）。
         */
        const val FIRST_FIX_GRACE_MS = 300_000L

        /** 陈旧后的重试延迟：重新订阅即重新注册，不需要退避。 */
        const val STALE_RETRY_DELAY_MS = 1_000L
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

/**
 * 定位“陈旧”：一段时间内没有收到任何 provider 的采样。
 *
 * 与 [LocationUnavailableException] 的区别：那个是“这台设备现在不允许/没有定位”，
 * 这个是“注册本来该在，但系统把它摘掉了”。后者重新注册就能恢复，所以重试策略不同。
 *
 * 为什么需要它：小米的 SSRU 会在锁屏后按应用权限档位把定位注册整组移除（2026-12-07 实测：
 * 记录中锁屏三分钟 0 个采样、里程停在 2 米），而 LocationManager 不会给监听器任何通知——
 * 唯一能观测到的就是“多久没见过点”。
 */
internal class LocationStaleException(
    val silentForMillis: Long,
) : Exception("location silent for ${silentForMillis}ms")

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
    // 0 表示 provider 不知道（API 26 起 hasVerticalAccuracy 才可靠）；当成 null 而不是“0 米精度”
    verticalAccuracyMeters = if (hasVerticalAccuracy()) verticalAccuracyMeters.takeIf { it > 0f } else null,
)
