package com.fshake.mapboard.data.location

import android.content.Context
import android.location.Criteria
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * 调试用的模拟轨迹注入。
 *
 * 为什么需要它：开发用的模拟器跑在另一台机器上，`adb emu geo fix` 是客户端直连本机
 * 5554 端口，跨机调用必然失败；而 shell（uid 2000）没有 MOCK_LOCATION 权限，`cmd location`
 * 的测试 provider 也加不了。所以要让“记录 → 库 → GPX → 着色”整条链路在设备上真跑一遍，
 * 只能由应用自己开一个 test provider 再往里写点。
 *
 * 只在 debug 包启用，且必须同时满足：
 * 1. `files/spike/inject-track` 存在（adp push 一个空文件即可，避免每次启动都自动跑）；
 * 2. 已授权 `adb shell appops set <包名> android:mock_location allow`。
 *
 * 路线写死在代码里（走 → 跑 → 走），2 秒一个点，正好压在本应用的采点门槛上。
 */
@Singleton
class SimulatedTrackInjector @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    private var job: Job? = null

    /** 有开关文件就开跑；返回是否真的起来了，便于启动日志里记一行。 */
    fun startIfRequested(): Boolean {
        if (job != null) return true
        val manager = context.getSystemService(LocationManager::class.java) ?: return false
        // 不在启动那一刻就开跑：开启记录的点击往往比冷启动晚一两秒，
        // 早跑掉的那几个点会白白丢掉。改成“等开关文件出现再开”，就能先点开始、再放开关。
        job = CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            while (!File(context.filesDir, FLAG_PATH).exists()) {
                delay(FLAG_POLL_MILLIS)
            }
            try {
                registerProvider(manager)
                Timber.i("模拟轨迹注入已开始：provider=%s，共 %d 点", PROVIDER, ROUTE_POINTS)
                runRoute(manager)
            } catch (e: SecurityException) {
                Timber.w(e, "模拟轨迹注入失败：缺少 mock_location 权限（appops set … android:mock_location allow）")
            } catch (e: IllegalArgumentException) {
                Timber.w(e, "模拟轨迹注入失败：provider %s 已存在或参数不合法", PROVIDER)
            }
        }
        return true
    }

    /** 停止注入并摘掉 provider；重复调用是空操作。 */
    fun stop() {
        job?.cancel()
        job = null
        runCatching { manager().removeTestProvider(PROVIDER) }
            .onFailure { Timber.w(it, "移除模拟 provider 失败") }
    }

    private fun manager(): LocationManager =
        context.getSystemService(LocationManager::class.java)
            ?: error("LocationManager 不可用")

    /**
     * 注册一个“卫星定位”型的 test provider。
     *
     * 参数用长重载（API 30 起标记废弃但仍在）：短重载要 `ProviderProperties`，minSdk 28 上不可用。
     *
     * 为什么要压 `WrongConstant`：这个重载的后两个参数在框架里要的是 `Criteria.POWER_LOW` /
     * `Criteria.ACCURACY_FINE`（数值 1/1），而 lint 按新 API 的 `ProviderProperties.*` 校验，
     * 认不出这个等值别名，于是报“Must be one of ProviderProperties…”。数值本来就相同，
     * 不是真问题；换新重载又要 API 31，与 minSdk 28 冲突。
     */
    @Suppress("DEPRECATION", "WrongConstant")
    private fun registerProvider(manager: LocationManager) {
        manager.addTestProvider(
            PROVIDER,
            /* requiresNetwork = */ false,
            /* requiresSatellite = */ true,
            /* requiresCell = */ false,
            /* hasMonetaryCost = */ false,
            /* supportsAltitude = */ true,
            /* supportsSpeed = */ true,
            /* supportsBearing = */ true,
            Criteria.POWER_LOW,
            Criteria.ACCURACY_FINE,
        )
        manager.setTestProviderEnabled(PROVIDER, true)
    }

    private suspend fun runRoute(manager: LocationManager) {
        var latitude = START_LATITUDE
        var longitude = START_LONGITUDE
        var index = 0
        for (leg in LEGS) {
            val steps = (leg.seconds / STEP_SECONDS).coerceAtLeast(1)
            repeat(steps) {
                val meters = leg.metersPerSecond * STEP_SECONDS
                val radians = Math.toRadians(leg.headingDegrees.toDouble())
                latitude += meters * cos(radians) / METERS_PER_DEGREE
                longitude += meters * sin(radians) /
                    (METERS_PER_DEGREE * cos(Math.toRadians(latitude)))
                val location = Location(PROVIDER).apply {
                    this.latitude = latitude
                    this.longitude = longitude
                    accuracy = ACCURACY_METERS
                    altitude = ALTITUDE_METERS
                    speed = leg.metersPerSecond.toFloat()
                    bearing = leg.headingDegrees.toFloat()
                    time = System.currentTimeMillis()
                    elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
                    verticalAccuracyMeters = 1f
                }
                manager.setTestProviderLocation(PROVIDER, location)
                index++
                delay(STEP_SECONDS * 1_000L)
            }
        }
        // 走完不摘 provider：地图上那个点还要留一会儿，用户能截图；下次启动会重建。
        Timber.i("模拟轨迹注入完成：%d 点", index)
    }

    private data class Leg(val headingDegrees: Int, val seconds: Int, val metersPerSecond: Double)

    companion object {
        const val PROVIDER = "mapboard_debug"

        /**
         * 清掉上一次进程被强杀时留下的 test provider。
         *
         * 为什么必须做：这个 provider 名在 `TrackPointFilter` 里是**优先来源**，残留下来之后
         * 真实的 `gps` 采样会全被判成 `INACTIVE_PROVIDER` 丢掉——表现为“记录中但一颗点都不落库”。
         * 进程退出时 `stop()` 正常会摘掉它，但强杀、崩溃、`am force-stop` 都走不到那里。
         */
        fun removeLeftoverProvider(context: Context) {
            val manager = context.getSystemService(LocationManager::class.java) ?: return
            runCatching { manager.removeTestProvider(PROVIDER) }
                .onFailure { Timber.w(it, "清理残留模拟 provider 失败") }
        }

        /** 触发开关：`files/spike/inject-track`。 */
        const val FLAG_PATH = "spike/inject-track"

        /** 开关检查间隔：写文件到真的开始注入之间最多差 1 秒。 */
        private const val FLAG_POLL_MILLIS = 1_000L

        private const val STEP_SECONDS = 2
        private const val METERS_PER_DEGREE = 111_194.93
        private const val ACCURACY_METERS = 5f
        private const val ALTITUDE_METERS = 20.0

        /** 与杭州老城区一致，地图打开时就能看见这条线。 */
        private const val START_LATITUDE = 30.2720
        private const val START_LONGITUDE = 120.1550

        /** 走 60 s → 跑 60 s → 走 45 s → 折返 45 s，速度差足够看出着色变化。 */
        private val LEGS = listOf(
            Leg(headingDegrees = 90, seconds = 60, metersPerSecond = 1.4),
            Leg(headingDegrees = 0, seconds = 60, metersPerSecond = 1.4),
            Leg(headingDegrees = 270, seconds = 60, metersPerSecond = 2.6),
            Leg(headingDegrees = 0, seconds = 60, metersPerSecond = 2.6),
            Leg(headingDegrees = 90, seconds = 45, metersPerSecond = 1.2),
            Leg(headingDegrees = 180, seconds = 45, metersPerSecond = 1.2),
        )

        private val ROUTE_POINTS = LEGS.sumOf { it.seconds / STEP_SECONDS }
    }
}
