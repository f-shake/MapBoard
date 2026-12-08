package com.fshake.mapboard.data.location

import android.annotation.SuppressLint
import android.content.Context
import android.os.Looper
import android.os.SystemClock
import com.fshake.mapboard.data.di.LocationManagerSource
import com.fshake.mapboard.domain.model.LocationSample
import com.fshake.mapboard.domain.repo.LocationAvailability
import com.fshake.mapboard.domain.repo.LocationSource
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import dagger.hilt.android.qualifiers.ApplicationContext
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
 * 用 Google Play 服务的 `FusedLocationProviderClient` 取定位。
 *
 * 为什么要有它（A10）：2026-12-08 小米14 实测，应用自己向 `LocationManager` 注册的三路监听
 * 在熄屏后**注册还在、一个点都不送**——`dumpsys location` 里系统的限流白名单只有
 * `com.google.android.gms`。也就是说把请求交给 GMS 是绕开厂商限流的唯一现成手段，
 * 具体选不选由设置里的开关决定（见 [SwitchableLocationSource]）。
 *
 * 与 [AndroidLocationSource] 同构：共用 [LocationTuning] 的调参、同一个采样映射、
 * 同一套两档看门狗与重试。差别只有“谁去注册”：这里不再逐个 provider 注册，也不区分
 * provider 优先级——GMS 自己融合。
 */
@Singleton
class GmsFusedLocationSource @Inject constructor(
    @ApplicationContext private val context: Context,
    /**
     * 只借它回答“这台设备的定位总开关/provider 是什么状态”。
     *
     * 可用性与用哪条实现无关：没有 provider、定位被关，GMS 也一样拿不到点；
     * 复用一份判定，避免两处口径不一致（`:app` 的权限流程读的是同一个答案）。
     * 注入接口而不是具体类：这里只需要一个结论，不需要知道它是谁算的。
     */
    @LocationManagerSource private val availabilitySource: LocationSource,
) : LocationSource {

    private val client: FusedLocationProviderClient by lazy {
        LocationServices.getFusedLocationProviderClient(context)
    }

    @SuppressLint("MissingPermission")
    private fun rawSamples(): Flow<LocationSample> = callbackFlow {
        val lastArrivalAt = AtomicLong(SystemClock.elapsedRealtime())
        val sawSample = AtomicBoolean(false)
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                // 一批里可能有多颗（系统补送缓存、或低功耗模式下攒批），逐颗送：
                // 采点策略按每颗自带的时间戳判断间隔，丢掉中间那些会让轨迹出现假的空档
                result.locations.forEach { location ->
                    sawSample.set(true)
                    lastArrivalAt.set(SystemClock.elapsedRealtime())
                    trySend(location.toSample(blankProvider = FUSED_PROVIDER))
                }
            }
        }
        val request = LocationRequest.Builder(
            Priority.PRIORITY_HIGH_ACCURACY,
            LocationTuning.UPDATE_INTERVAL_MS,
        )
            .setMinUpdateIntervalMillis(LocationTuning.UPDATE_INTERVAL_MS)
            .setMinUpdateDistanceMeters(LocationTuning.MIN_UPDATE_DISTANCE_M)
            // 0 = 不攒批：攒批会把几颗点一起送到，蓝点一卡一卡地跳
            .setMaxUpdateDelayMillis(0)
            // 不等“高精度”再上报：等下去会长时间一个点都没有，蓝点与里程都会冻住
            .setWaitForAccurateLocation(false)
            .build()
        try {
            client.requestLocationUpdates(request, callback, Looper.getMainLooper())
                .addOnFailureListener { error ->
                    // 注册是异步的：失败可能发生在订阅之后（服务被禁用、参数被拒），
                    // 用 close 让上层按可重试处理，而不是留下一条永远空的流
                    Timber.w(error, "融合定位注册失败")
                    close(GmsRequestFailedException(error))
                }
        } catch (e: SecurityException) {
            // 权限在 `:app` 判定；这里是“判定之后又被撤掉”的兜底，交回上层重试
            Timber.w(e, "融合定位注册失败（权限不足）")
            close(GmsRequestFailedException(e))
            awaitClose { }
            return@callbackFlow
        }
        // 看门狗：厂商既可能整组摘掉注册（LocationManager 那条路），也可能让 GMS 停止投递。
        // 应用能观测到的只有“多久没见过点”，所以两档阈值与 [AndroidLocationSource] 共用。
        val watchdog = launch {
            while (isActive) {
                delay(LocationTuning.STALE_WATCHDOG_CHECK_MS)
                val timeout = if (sawSample.get()) {
                    LocationTuning.STALE_TIMEOUT_MS
                } else {
                    LocationTuning.FIRST_FIX_GRACE_MS
                }
                val silentFor = SystemClock.elapsedRealtime() - lastArrivalAt.get()
                if (silentFor >= timeout) {
                    Timber.w("融合定位 %d 秒没有采样，重建注册", silentFor / 1000)
                    close(LocationStaleException(silentFor))
                    return@launch
                }
            }
        }
        awaitClose {
            watchdog.cancel()
            runCatching { client.removeLocationUpdates(callback) }
                .onFailure { Timber.w(it, "融合定位注销失败") }
        }
    }
        // 与 AndroidLocationSource 同一个理由：缓冲满时丢**最旧**的，丢最新会让位置停在过去
        .buffer(capacity = LocationTuning.SAMPLE_BUFFER, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    private val shareScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * 采样共享：记录协程与蓝点桥共用一条上游流。
     *
     * 任何中断都退避后重新订阅（等价于重新 `requestLocationUpdates`）：这条流一旦正常结束，
     * 上层就再也不会收到点，而“权限被撤/服务不可用”本来就是可以恢复的状态。
     */
    private val sharedSamples: Flow<LocationSample> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        rawSamples()
            .retryWhen { error, attempt ->
                val wait = when (error) {
                    // 陈旧不是“设备没定位”，而是投递停了：立刻重订阅，不必退避
                    is LocationStaleException -> LocationTuning.STALE_RETRY_DELAY_MS
                    else -> retryDelayMillis(attempt)
                }
                Timber.i("融合定位中断（%s），%d 毫秒后重试", error.message, wait)
                delay(wait)
                true
            }
            .shareIn(
                scope = shareScope,
                started = SharingStarted.WhileSubscribed(
                    stopTimeoutMillis = LocationTuning.SHARE_STOP_TIMEOUT_MS,
                ),
                replay = 1,
            )
    }

    override fun samples(): Flow<LocationSample> = sharedSamples

    override fun availability(): LocationAvailability = availabilitySource.availability()
}

/** 融合定位在某些 GMS 版本上不给 provider 名，用这个兜底，见 `LocationSupport.toSample`。 */
private const val FUSED_PROVIDER = "fused"

/**
 * 融合定位注册失败（异步失败或权限被撤）。
 *
 * 与 [LocationUnavailableException] 分开：那个携带 `ProviderPlan` 的结论、由 `:app` 映射成
 * “定位关了/设备不支持”，这里只是“这一次没注册上”，上层按可重试处理即可。
 */
internal class GmsRequestFailedException(cause: Throwable) : Exception(cause)
