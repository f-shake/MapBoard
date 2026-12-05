package com.fshake.mapboard.data.location

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.fshake.mapboard.domain.model.BarometerReading
import com.fshake.mapboard.domain.repo.BarometerSource
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import timber.log.Timber

/**
 * 用 `SensorManager` 的 `TYPE_PRESSURE` 读气压。
 *
 * 冷流：收集即注册、取消即注销。气压传感器不是所有设备都有（模拟器与部分平板没有），
 * 所以 [isAvailable] 与 [readings] 都要能表达“没有传感器”，而不是让上层去猜。
 *
 * 单位：`SensorEvent.values[0]` 就是 hPa，不需要换算——把它当 Pa 再除 100 会得到
 * 10 hPa 的离谱读数，气压高度差会直接跳到几万米。
 */
@Singleton
class AndroidBarometerSource @Inject constructor(
    @ApplicationContext private val context: Context,
) : BarometerSource {

    private val manager: SensorManager? by lazy {
        context.getSystemService(SensorManager::class.java)
    }

    private fun sensor(): Sensor? = runCatching {
        manager?.getDefaultSensor(Sensor.TYPE_PRESSURE)
    }.getOrNull()

    override fun isAvailable(): Boolean = sensor() != null

    override fun readings(): Flow<BarometerReading> = callbackFlow {
        val target = sensor()
        if (target == null) {
            // 没有传感器：空流直接结束。上层据此让气压那两格整块消失
            close()
            awaitClose { }
            return@callbackFlow
        }
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val hpa = event.values.firstOrNull()?.toDouble() ?: return
                if (!hpa.isFinite() || hpa <= 0.0) {
                    return
                }
                // 时间用墙钟而不是 event.timestamp（后者是开机以来的纳秒）：
                // 采点要把气压读数与定位采样按时刻对齐，必须同一套时间基准。
                trySend(BarometerReading(pressureHpa = hpa, timeUtc = Instant.now()))
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        val registered = runCatching {
            manager?.registerListener(listener, target, SensorManager.SENSOR_DELAY_NORMAL) == true
        }.getOrElse { error ->
            Timber.w(error, "气压传感器注册失败")
            false
        }
        if (!registered) {
            close()
            awaitClose { }
            return@callbackFlow
        }
        awaitClose {
            runCatching { manager?.unregisterListener(listener) }
                .onFailure { Timber.w(it, "气压传感器注销失败") }
        }
    }
}
