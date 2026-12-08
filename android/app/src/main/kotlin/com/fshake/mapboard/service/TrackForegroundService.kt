package com.fshake.mapboard.service

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import com.fshake.mapboard.domain.AppDispatchers
import com.fshake.mapboard.domain.error.TrackNotice
import com.fshake.mapboard.domain.model.TrackSessionState
import com.fshake.mapboard.domain.repo.SettingsRepository
import com.fshake.mapboard.domain.repo.TrackRepository
import com.fshake.mapboard.ui.track.recordingDurationMillis
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * 轨迹记录的前台服务：把“正在记录”这件事挂在一个系统优先保留的载体上。
 *
 * 为什么非要前台服务：Android 8 起后台进程随时可能被回收，而一次徒步记录可能持续几小时，
 * 没有前台身份，用户把应用切到后台后记录就会断在没人知道的地方。location 类型正是为这种
 * “用户在别处、定位仍要继续”的场景准备的，权限上要求 ACCESS_FINE_LOCATION 与
 * FOREGROUND_SERVICE_LOCATION（见 AndroidManifest 与 [TrackPermissions]）。
 *
 * 服务本身不做记录：采样、过滤、写库都在 `TrackRepository` 自己的协程作用域里，服务只负责
 * 留在前台、刷新通知、接停止指令。这样 Activity 销毁或重建都不影响记录。
 *
 * 为什么返回 START_NOT_STICKY：进程被杀后自动重启会把“中断”伪装成连续记录，而且重启时
 * 权限可能已经被撤。中断的代价由“未结束会话可续记”兜住，不需要静默重启。
 */
@AndroidEntryPoint
class TrackForegroundService : Service() {

    @Inject
    lateinit var repository: TrackRepository

    @Inject
    lateinit var notifications: TrackNotifications

    @Inject
    lateinit var dispatchers: AppDispatchers

    @Inject
    lateinit var settings: SettingsRepository

    /** 服务侧只跑主线程上的轻活（读状态、刷通知），耗时的收尾交给 repository。 */
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** 通知刷新协程的句柄：收尾前要先让它停透，免得它拿旧统计又刷一次通知。 */
    private var refreshJob: Job? = null

    /** 第一次 startForeground 之后才允许定时刷新，避免服务还没转前台就抢跑。 */
    private var foregroundShown = false

    override fun onCreate() {
        super.onCreate()
        // 渠道必须先建好，否则 API 26+ 的通知会被系统静默丢弃
        notifications.ensureChannel()
        refreshJob = serviceScope.launch {
            // 间隔跟设置里的“通知更新间隔”走（默认 60 秒，用户 2026-12-08 要求“每分钟一次”）：
            // 用时只显示到分钟，重建再密也不会更快变；太密只会撞上系统对同一条通知的更新节流
            // （见计划 §2.7）。
            while (isActive) {
                val seconds = settings.settings.value.notificationIntervalSeconds
                delay(seconds.coerceAtLeast(1) * 1_000L)
                if (!foregroundShown) {
                    continue
                }
                // 会话已经不在记录了（采集协程写库失败后自己退回 Idle、界面那边没人调 stop），
                // 服务与“轨迹记录 用时…”通知就会一直挂着。§7 要求任何错误路径都保证通知消失，
                // 而界面被销毁时没有任何调用方会来停我们——只能自己看状态。
                if (repository.session.value.let { it !is TrackSessionState.Recording && it != TrackSessionState.Stopping }) {
                    Timber.i("会话已不在记录，停止轨迹前台服务")
                    stopSelf()
                    return@launch
                }
                try {
                    showForegroundNotification()
                } catch (e: SecurityException) {
                    // Android 14 起每次 startForeground 都会重新校验 location 类型的权限。
                    // 记录途中用户在设置里把“精确位置”撤掉，这里就会抛 SecurityException；
                    // 让它在主线程作用域里冒出去会直接崩掉进程，而此时记录本来也继续不了，
                    // 所以按“记录无法继续”收尾：停服务，收尾逻辑统一走 onDestroy。
                    Timber.w(e, "刷新轨迹通知被拒，定位权限可能已被撤销，停止记录")
                    repository.postNotice(TrackNotice.PermissionRevoked)
                    stopSelf()
                    return@launch
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            // 停止动作只要求服务自己退出：停记录、生成 GPX、撤通知都集中在 onDestroy
            stopSelf()
            return START_NOT_STICKY
        }

        // 从 startForegroundService 起系统只给 5 秒把服务变成前台（Android 12 起超时直接崩溃），
        // 所以别等统计就绪，先用当前（可能还是空的）统计把前台身份亮出来。
        // 首次调用没有兜底：记录途中权限被撤时这里会抛 SecurityException，那等于“这台设备
        // 现在不允许 location 前台服务”，继续留着服务没有任何意义，收尾走 onDestroy。
        try {
            showForegroundNotification()
        } catch (e: SecurityException) {
            Timber.w(e, "轨迹前台服务启动被拒（定位权限可能已被撤销）")
            // 只说日志等于“记录中 → 未记录”，用户不知道是自己撤了权限（E10）
            repository.postNotice(TrackNotice.PermissionRevoked)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        val pendingRefresh = refreshJob

        // 顺序不能反：先停刷新，再用独立作用域收尾。
        // 收尾要“停止记录 + 落最终统计 + 生成 GPX”，这段如果跟着 serviceScope 一起被取消，
        // 就会留下一条永远“记录中”的会话和一份没写完的文件。
        serviceScope.cancel()

        // 独立作用域 + NonCancellable：服务销毁后这段仍要跑完，用完即弃。
        // dispatchers.io 是因为收尾会写文件；join 在等刷新协程真正退出（cancel 只是请求，
        // 它可能还停在 delay 里），这样不会出现“收尾写完文件、旧协程又刷一次通知”的竞态。
        CoroutineScope(SupervisorJob() + dispatchers.io).launch {
            withContext(NonCancellable) {
                runCatching { pendingRefresh?.join() }
                    .onFailure { Timber.w(it, "等待轨迹通知刷新协程退出失败") }
                runCatching { repository.onServiceStopped() }
                    .onFailure { Timber.e(it, "停止轨迹记录失败") }
            }
        }

        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    /**
     * 前台服务运行时长上限的回调。
     *
     * location 类型本身不在 Android 15 的 6 小时限制名单里（受限的是 dataSync 与
     * mediaProcessing），但契约上系统仍然可能因为别的原因走到这里；一旦回调，几秒内不自停
     * 就会以 ForegroundServiceDidNotStopInTime 崩溃，所以这里立刻收尾：停止记录的那一步
     * 仍然由 onDestroy 里的 [TrackRepository.onServiceStopped] 完成。
     *
     * 关于“超时停止”这个一次性提示：服务注入的是 `TrackRepository` 接口，而接口上就有
     * [TrackRepository.postNotice]，与 FTP 侧 `FtpForegroundService` 的做法一致——先把提示
     * 投出去，再让 onDestroy 收尾。用户在界面关着的时候也能在下次进来时看到“已停止”。
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        // onTimeout(startId, fgsType) 是 API 35 才有的方法；低版本系统根本不会回调到这里。
        // 包一层 SDK 判断只是为了让 lint 的 minSdk 检查通过（compileSdk 36 可以直接 override）。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            super.onTimeout(startId, fgsType)
        }
        Timber.w("轨迹前台服务到达系统运行时长上限，停止记录（startId=%d）", startId)
        repository.postNotice(TrackNotice.StoppedByTimeout)
        stopSelf()
    }

    /**
     * 用当前统计重建前台通知。
     *
     * 用时按墙钟算（`recordingDurationMillis`），不直接用 `stats.durationMillis`：后者是
     * “最后一颗落库点 − 会话开始”，地铁、隧道里没有点可落时会冻住（用户 2026-12-08 看到
     * 通知停在 4 分钟）。口径与气泡、底栏、抽屉一致。
     *
     * 刷新走再次 startForeground 而不是 NotificationManager.notify：前台通知本来就由服务
     * 自己更新，这样也避开 Android 13 起 notify 必须带 POST_NOTIFICATIONS 检查的那条路。
     */
    private fun showForegroundNotification() {
        val stats = repository.stats.value
        val recording = repository.session.value as? TrackSessionState.Recording
        val elapsedMillis = recordingDurationMillis(
            statsDurationMillis = stats?.durationMillis ?: 0L,
            startedAtUtc = recording?.session?.startedAtUtc,
            nowMillis = System.currentTimeMillis(),
        )
        val notification = notifications.running(
            stats = stats,
            elapsedMillis = elapsedMillis,
            // 速度单位跟随设置：通知里的数字必须与界面里的一致
            speedUnit = settings.settings.value.speedUnit,
        )

        // 三参数 startForeground 与 location 常量都是 API 29 才有的；API 28 只能退回两参数，
        // 类型信息被忽略，但服务仍然是前台服务（manifest 里的 type 也只在 API 29+ 生效）。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                TrackNotifications.NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
            )
        } else {
            startForeground(TrackNotifications.NOTIFICATION_ID, notification)
        }
        foregroundShown = true
    }

    companion object {
        /** 应用内拉起服务。 */
        const val ACTION_START = "com.fshake.mapboard.action.START_TRACK"

        /** 通知栏的“停止”：只用来让已运行的服务自己收尾。 */
        const val ACTION_STOP = "com.fshake.mapboard.action.STOP_TRACK"
    }
}
