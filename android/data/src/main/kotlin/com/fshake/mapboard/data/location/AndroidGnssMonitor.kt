package com.fshake.mapboard.data.location

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.GnssStatus
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import com.fshake.mapboard.domain.model.GnssSnapshot
import com.fshake.mapboard.domain.repo.GnssMonitor
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import timber.log.Timber

/**
 * 系统的 GNSS 卫星状态（可视数 / 定解数）。
 *
 * 冷流：收集即注册 `GnssStatus.Callback`、取消即注销，由仓储在记录期间才订阅——
 * 没在记录时卫星数没有任何用途，常驻订阅只会白耗电。
 *
 * 三条降级路径都不影响记录本身：
 * 1. 没有 GPS 硬件（平板上常见）：[isAvailable] 为 false，界面整格不显示；
 * 2. 注册抛 `SecurityException`（Android 12+ 只给“大致位置”、或厂商 ROM 拦截）：
 *    流立即结束，只记一条 warn；
 * 3. 回调一直不来：流保持打开但没数据，界面那一格自然不出现。
 */
@Singleton
class AndroidGnssMonitor @Inject constructor(
    @ApplicationContext private val context: Context,
) : GnssMonitor {

    private val manager: LocationManager? by lazy {
        context.getSystemService(LocationManager::class.java)
    }

    override fun isAvailable(): Boolean = runCatching {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_LOCATION_GPS)
    }.getOrDefault(false) && manager != null

    /**
     * 注册 `GnssStatus` 回调并持续发快照。
     *
     * 权限由 `:app` 的门禁负责（记录前必须拿到 FINE）：这里不再查一次，否则两处口径会分叉。
     * 框架真的拒绝时抛的是 `SecurityException`，下面按“卫星格不显示”降级处理，
     * 所以 lint 的 `MissingPermission` 在这里是误报。
     */
    @SuppressLint("MissingPermission")
    override fun snapshots(): Flow<GnssSnapshot?> = callbackFlow {
        val locationManager = manager
        if (!isAvailable() || locationManager == null) {
            // 没有 GPS 硬件：发一条 null 让上层知道“这一格不用画”，然后结束
            trySend(null)
            close()
            awaitClose { }
            return@callbackFlow
        }
        val callback = object : GnssStatus.Callback() {
            override fun onSatelliteStatusChanged(status: GnssStatus) {
                var inFix = 0
                for (index in 0 until status.satelliteCount) {
                    if (status.usedInFix(index)) {
                        inFix += 1
                    }
                }
                trySend(GnssSnapshot(satellitesInView = status.satelliteCount, satellitesInFix = inFix))
            }
        }
        val registered = try {
            // 回调落主线程：与其它定位回调同一线程，省一次线程切换
            locationManager.registerGnssStatusCallback(callback, Handler(Looper.getMainLooper()))
            true
        } catch (e: SecurityException) {
            Timber.w(e, "GNSS 状态注册被拒（权限不足），卫星格不显示")
            false
        } catch (e: Exception) {
            Timber.w(e, "GNSS 状态注册失败，卫星格不显示")
            false
        }
        if (!registered) {
            trySend(null)
            close()
            awaitClose { }
            return@callbackFlow
        }
        awaitClose {
            runCatching { locationManager.unregisterGnssStatusCallback(callback) }
                .onFailure { Timber.w(it, "GNSS 状态注销失败") }
        }
    }
}
