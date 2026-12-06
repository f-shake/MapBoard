package com.fshake.mapboard.debug

import android.content.Context
import android.location.Criteria
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import com.fshake.mapboard.data.location.TrackDebugProvider
import java.io.File
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * 调试用的模拟轨迹注入（只在 debug 变体里编译）。
 *
 * 为什么需要它：开发用的模拟器跑在另一台机器上，`adb emu geo fix` 是客户端直连本机
 * 5554 端口，跨机调用必然失败；而 shell（uid 2000）没有 MOCK_LOCATION 权限，`cmd location`
 * 的测试 provider 也加不了。所以要让“记录 → 库 → GPX → 着色”整条链路在设备上真跑一遍，
 * 只能由应用自己开一个 test provider 再往里写点。
 *
 * 三条前提缺一不可：
 * 1. 这是 debug 包（整份文件只参与 debug 编译）；
 * 2. `files/spike/inject-track` 存在（adb push 一个空文件即可，避免每次启动都自动跑）；
 * 3. 已授权 `adb shell appops set <包名> android:mock_location allow`。
 *
 * 路线写死在代码里（走 → 跑 → 折返），2 秒一个点，正好压在本应用的采点门槛上。
 * 主代码通过 `DebugTrackHooks` 反射调用这里的顶层函数（main 源集看不到 debug 类）。
 */
private var job: Job? = null

/** 有开关文件就开跑；返回是否真的起来了，便于启动日志里记一行。 */
fun startSimulatedTrackIfRequested(context: Context): Boolean {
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
            Timber.i("模拟轨迹注入已开始：provider=%s，共 %d 点", TrackDebugProvider.SIMULATED, ROUTE_POINTS)
            runRoute(manager)
        } catch (e: SecurityException) {
            // Android 16 起 removeTestProvider / setTestProviderLocation 都会查 appops；
            // 没授权时报 SecurityException。只记一行，不打断启动。
            Timber.w(e, "模拟轨迹注入失败：缺少 mock_location 权限（appops set … android:mock_location allow）")
        } catch (e: IllegalArgumentException) {
            Timber.w(e, "模拟轨迹注入失败：provider %s 已存在或参数不合法", TrackDebugProvider.SIMULATED)
        }
    }
    return true
}

/**
 * 清掉上一次进程被强杀时留下的 test provider。
 *
 * 为什么必须做：这个 provider 名在采点策略里是**优先来源**，残留下来之后真实的 `gps`
 * 采样会全被判成“低优先级”丢掉——表现为“记录中但一颗点都不落库”。`stop()` 正常会摘掉它，
 * 但强杀、崩溃、`am force-stop` 都走不到那里。
 */
fun removeLeftoverSimulatedProvider(context: Context) {
    val manager = context.getSystemService(LocationManager::class.java) ?: return
    runCatching { manager.removeTestProvider(TrackDebugProvider.SIMULATED) }
        .onFailure { Timber.w(it, "清理残留模拟 provider 失败") }
}

private fun manager(context: Context): LocationManager =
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
        TrackDebugProvider.SIMULATED,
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
    manager.setTestProviderEnabled(TrackDebugProvider.SIMULATED, true)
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
            val location = Location(TrackDebugProvider.SIMULATED).apply {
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
            manager.setTestProviderLocation(TrackDebugProvider.SIMULATED, location)
            index++
            delay(STEP_SECONDS * 1_000L)
        }
    }
    // 走完不摘 provider：地图上那个点还要留一会儿，用户能截图；下次启动会重建。
    Timber.i("模拟轨迹注入完成：%d 点", index)
}

private data class Leg(val headingDegrees: Int, val seconds: Int, val metersPerSecond: Double)

/** 触发开关：`files/spike/inject-track`。 */
private const val FLAG_PATH = "spike/inject-track"

/** 开关检查间隔：写文件到真的开始注入之间最多差 1 秒。 */
private const val FLAG_POLL_MILLIS = 1_000L

private const val STEP_SECONDS = 2
private const val METERS_PER_DEGREE = 111_194.93
private const val ACCURACY_METERS = 5f
private const val ALTITUDE_METERS = 20.0

/** 与杭州老城区一致，地图打开时就能看见这条线。 */
private const val START_LATITUDE = 30.2720
private const val START_LONGITUDE = 120.1550

/** 走 60 s → 跑 60 s → 折返，速度差足够看出着色变化。 */
private val LEGS = listOf(
    Leg(headingDegrees = 90, seconds = 60, metersPerSecond = 1.4),
    Leg(headingDegrees = 0, seconds = 60, metersPerSecond = 1.4),
    Leg(headingDegrees = 270, seconds = 60, metersPerSecond = 2.6),
    Leg(headingDegrees = 0, seconds = 60, metersPerSecond = 2.6),
    Leg(headingDegrees = 90, seconds = 45, metersPerSecond = 1.2),
    Leg(headingDegrees = 180, seconds = 45, metersPerSecond = 1.2),
)

private val ROUTE_POINTS = LEGS.sumOf { it.seconds / STEP_SECONDS }
