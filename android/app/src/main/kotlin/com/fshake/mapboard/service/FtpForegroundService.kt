package com.fshake.mapboard.service

import android.annotation.SuppressLint
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import com.fshake.mapboard.data.ftpserver.FtpServerConfig
import com.fshake.mapboard.data.ftpserver.FtpServerRepositoryImpl
import com.fshake.mapboard.domain.model.FtpServerState
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * FTP 的前台服务：把 MINA 的监听挂在一个用户看得见、系统优先保留的载体上。
 *
 * 为什么非要前台服务：Android 8 起后台进程随时可能被回收，而一次传输可能持续几分钟，
 * 没有前台通知，用户传到一半就会碰上连接被系统掐断。dataSync 类型允许长时间运行，
 * 但 Android 15 起有 6 小时上限，到点由 [onTimeout] 收尾。
 *
 * 为什么返回 START_NOT_STICKY：进程被杀后自动重启，用户会看到一个自己没开过却在监听的
 * FTP 端口；宁可让用户回应用里重新点一次。
 */
@AndroidEntryPoint
class FtpForegroundService : Service() {

    @Inject
    lateinit var repository: FtpServerRepositoryImpl

    @Inject
    lateinit var notifications: FtpNotifications

    /** 服务侧只跑主线程上的轻活，耗时的 MINA 启停由 repository 自己切线程。 */
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    /** 同一服务实例被重复 ACTION_START 拉起时，不要重复启动 MINA。 */
    private var startRequested = false

    /** 启动协程的句柄：收尾时要等它彻底结束，避免“边启动边停止”同时动 MINA。 */
    private var startJob: Job? = null

    /** 最近一次读到的地址文案；重复 ACTION_START 时用它，别把已有地址冲成“暂无”。 */
    private var addressText = ""

    override fun onCreate() {
        super.onCreate()
        // 渠道必须先建好，否则 API 26+ 的通知会被系统静默丢弃
        notifications.ensureChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            // 停止动作只要求服务自己退出：停 MINA、释放锁、撤通知都集中在 onDestroy
            stopSelf()
            return START_NOT_STICKY
        }

        // 从 startForegroundService 起系统只给 5 秒把服务变成前台（Android 12 起超时直接崩溃），
        // 所以先亮前台身份再启动 MINA；地址要等真正监听之后才有，先用上次读到的文案。
        showForegroundNotification(addressText)

        if (!startRequested) {
            startRequested = true
            startJob = serviceScope.launch {
                try {
                    startServer()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    // 兜底：刷新通知之类的小问题不该让进程崩掉，服务继续跑，日志里有原因
                    Timber.e(e, "FTP 服务启动流程异常")
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        val pendingStart = startJob
        serviceScope.cancel()

        // 服务销毁时一律回调 onServiceStopped：仓储只在 Starting/Running 时把它改回 Stopped，
        // 启动失败的 Failed 原因会留着给界面显示。
        // 收尾不能跟着 serviceScope 一起取消（上面已经 cancel）：MINA 的监听端口必须在
        // 服务消失前真正关掉，所以用独立作用域跑一次性收尾，用完即弃。
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate).launch {
            // 等启动协程退出再停 MINA，否则可能这边刚停完、那边又把监听拉起来
            pendingStart?.join()
            runCatching { repository.onServiceStopped() }
                .onFailure { Timber.e(it, "停止 FTP 服务失败") }
        }
        releaseLocks()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    /**
     * Android 15 对 dataSync 前台服务的 6 小时上限回调。
     *
     * 系统给一次回调，几秒内不自停就会以 ForegroundServiceDidNotStopInTime 崩溃，
     * 所以这里报一条“被系统停了”的提示并立刻收尾。
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        // onTimeout(startId, fgsType) 是 API 35 才有的方法；低版本系统根本不会回调到这里。
        // 包一层 SDK 判断只是为了让 lint 的 minSdk 检查通过（compileSdk 36 可以直接 override）。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            super.onTimeout(startId, fgsType)
        }
        repository.handleSystemTimeout()
        stopSelf()
    }

    private suspend fun startServer() {
        val started = try {
            repository.runServer()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Timber.e(e, "FTP 服务启动异常")
            false
        }
        if (!started) {
            // 失败原因已经由 repository 写进 state，界面从那里读；服务没有继续存在的理由
            Timber.w("FTP 服务未能启动，停止前台服务")
            stopSelf()
            return
        }

        // 拿不到锁不该让 FTP 起不来：最坏只是息屏后网络被系统收紧，比服务直接失败好
        acquireLocks()

        val addresses = refreshNotification()
        if (addresses.isEmpty()) {
            // 刚连上 Wi-Fi 时地址往往还没就绪；等 3 秒补一次，只补一次，不做常驻轮询
            delay(ADDRESS_RETRY_DELAY_MS)
            refreshNotification()
        }
    }

    /**
     * 用当前地址刷新常驻通知，返回这次读到的地址。
     *
     * 刷新走再次 startForeground 而不是 NotificationManager.notify：前台通知本来就由服务
     * 自己更新，这样也避开 Android 13 起 notify 必须带 POST_NOTIFICATIONS 检查的那条路。
     */
    private fun refreshNotification(): List<String> {
        val addresses = runCatching { repository.localAddresses() }
            .onFailure { Timber.w(it, "读取本机地址失败，通知里先显示无地址") }
            .getOrDefault(emptyList())
        // 正文要能“照抄给电脑”：只给 IP 等于少一半信息，端口要从运行态取（A3清单D9）
        val port = (repository.state.value as? FtpServerState.Running)?.port
            ?: FtpServerConfig.DEFAULT_PORT
        addressText = addresses.joinToString(ADDRESS_SEPARATOR) { "$it:$port" }
        showForegroundNotification(addressText)
        return addresses
    }

    private fun showForegroundNotification(text: String) {
        val notification = notifications.running(text)
        // 三参数 startForeground 与 dataSync 常量都是 API 29 才有的；API 28 只能退回两参数，
        // 类型信息被忽略，但服务仍然是前台服务。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                FtpNotifications.NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(FtpNotifications.NOTIFICATION_ID, notification)
        }
    }

    /**
     * 拿 CPU 与 Wi-Fi 锁，让息屏后传输还能继续；已经拿过就是空操作。
     *
     * 抑制两条 lint：`WakelockTimeout` 要的是 10 分钟超时，但 FTP 的存活时间由服务本身
     * 决定（通知栏停止、系统 6 小时上限），超时会把长传输掐断；`Wakelock` 的流分析只看
     * 单个方法，看不到锁是在 onDestroy 里统一释放的。
     */
    @SuppressLint("WakelockTimeout", "Wakelock")
    private fun acquireLocks() {
        if (wakeLock == null) {
            runCatching {
                wakeLock = getSystemService(PowerManager::class.java)
                    ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, LOCK_TAG)
                    ?.apply {
                        setReferenceCounted(false)
                        // 不用带超时的 acquire：FTP 能跑多久由服务本身决定（通知栏停止、系统 6 小时
                        // 上限），10 分钟超时反而会把长时间传输中途掐断。
                        acquire()
                    }
            }.onFailure { Timber.w(it, "获取 CPU 唤醒锁失败，FTP 继续运行") }
        }
        if (wifiLock == null) {
            runCatching {
                wifiLock = applicationContext.getSystemService(WifiManager::class.java)
                    ?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, LOCK_TAG)
                    ?.apply {
                        setReferenceCounted(false)
                        acquire()
                    }
            }.onFailure { Timber.w(it, "获取 Wi-Fi 锁失败，FTP 继续运行") }
        }
    }

    /** 幂等释放：锁可能压根没拿到，释放失败也只记日志，不影响服务退出。 */
    private fun releaseLocks() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
            .onFailure { Timber.w(it, "释放 CPU 唤醒锁失败") }
        wakeLock = null
        runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
            .onFailure { Timber.w(it, "释放 Wi-Fi 锁失败") }
        wifiLock = null
    }

    companion object {
        /** 应用内拉起服务。 */
        const val ACTION_START = "com.fshake.mapboard.action.FTP_START"

        /** 通知栏的“停止”：只用来让已运行的服务自己收尾。 */
        const val ACTION_STOP = "com.fshake.mapboard.action.FTP_STOP"

        private const val LOCK_TAG = "MapBoard:ftp"
        private const val ADDRESS_SEPARATOR = " / "
        private const val ADDRESS_RETRY_DELAY_MS = 3_000L
    }
}
