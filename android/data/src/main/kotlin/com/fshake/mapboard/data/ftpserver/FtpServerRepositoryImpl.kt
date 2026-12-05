package com.fshake.mapboard.data.ftpserver

import com.fshake.mapboard.data.AppFiles
import com.fshake.mapboard.domain.AppDispatchers
import com.fshake.mapboard.domain.error.FileChannelError
import com.fshake.mapboard.domain.error.FileChannelNotice
import com.fshake.mapboard.domain.model.FtpServerState
import com.fshake.mapboard.domain.repo.FtpDirectory
import com.fshake.mapboard.domain.repo.FtpServerRepository
import com.fshake.mapboard.domain.repo.FtpStartResult
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * FTP 状态机：状态是唯一的真相，服务本身只在状态允许时被启停。
 *
 * 两条入口分工固定：界面调 [start] 只负责“把前台服务拉起来”，真正的 MINA 由服务线程在
 * [runServer] 里启动；服务销毁时回调 [onServiceStopped]。这样“界面没人看时服务仍在跑”
 * 与“服务死了界面立刻显示已停止”是同一份 [state]，不需要另存一份标志位。
 */
@Singleton
class FtpServerRepositoryImpl internal constructor(
    private val appFiles: AppFiles,
    private val launcher: FtpServiceLauncher,
    private val serverFactory: FtpsServerFactory,
    private val dispatchers: AppDispatchers,
    private val readyTimeoutMillis: Long,
    /**
     * 地址来源。生产为 null（走 [collectNetworkAddresses]）；单测注入固定列表，
     * 这样“没有可用地址”这条分支不依赖跑测试那台机器的网卡。
     */
    private val addressProvider: (() -> List<String>)? = null,
    /** 地址预检的重试间隔；单测缩到毫秒级，免得每条用例真睡 3 秒。 */
    private val addressRetryMillis: Long = DEFAULT_ADDRESS_RETRY_MILLIS,
) : FtpServerRepository {

    /**
     * Hilt 用的构造器：等待上限固定为默认值。
     *
     * 测试走另一个构造器把上限缩到几十毫秒，所以不把这个参数放进 Hilt 构造器靠默认值解决：
     * Dagger 不会替我们填 Kotlin 默认参数，多出来的 `Long` 会让图里找不到绑定。
     */
    @Inject
    constructor(
        appFiles: AppFiles,
        launcher: FtpServiceLauncher,
        serverFactory: FtpsServerFactory,
        dispatchers: AppDispatchers,
    ) : this(appFiles, launcher, serverFactory, dispatchers, DEFAULT_READY_TIMEOUT_MILLIS)

    private val mutableState = MutableStateFlow<FtpServerState>(FtpServerState.Stopped)

    override val state: StateFlow<FtpServerState> = mutableState.asStateFlow()

    /**
     * 一次性提示只留最近一条：界面每次显示都先 [takeNotice]，旧提示多了也没有意义。
     * `getAndSet(null)` 保证同一条提示只被取走一次，不会被两个入口各弹一遍。
     */
    private val pendingNotice = AtomicReference<FileChannelNotice?>(null)

    /**
     * 串行化“真正启停 MINA”这一段。
     *
     * 只包服务实例的创建、赋值与销毁；绝不能把 [start] 里等状态的那段包进来——
     * 状态要由服务线程的 [runServer] 推进，持锁等待会把自己锁死。
     */
    private val serverLock = Mutex()

    private var server: FtpsServer? = null

    /**
     * 这次对外暴露哪个目录。
     *
     * [runServer] 由前台服务调用，拿不到界面选的参数，只能靠这里事先记下（同一个进程里的
     * 单例）。运行中不给换目录——原版也是把整组单选禁掉的。
     */
    private var directory: FtpDirectory = FtpDirectory.MAP_PACKAGE

    override suspend fun start(directory: FtpDirectory): FtpStartResult {
        this.directory = directory
        val current = state.value
        if (current is FtpServerState.Running) {
            return FtpStartResult.Started(current)
        }
        // 没有可用地址时启动服务只会让用户看到“已开启”却连不上；先查一次再判
        if (!hasUsableAddress()) {
            val error = FileChannelError.NoAddress
            mutableState.value = FtpServerState.Failed(error)
            return FtpStartResult.Failed(error)
        }
        // 先落到 Starting 再拉服务：服务可能立刻回调 runServer/onServiceStopped，
        // 晚一步写就会把 Running 盖回 Starting
        mutableState.value = FtpServerState.Starting
        if (!launcher.start()) {
            val error = FileChannelError.StartFailed(LAUNCH_DENIED_DETAIL)
            mutableState.value = FtpServerState.Failed(error)
            return FtpStartResult.Failed(error)
        }
        // 只订阅状态变化，不用 delay 轮询：状态由服务线程推过来
        val ready = withTimeoutOrNull(readyTimeoutMillis) {
            state.first { it is FtpServerState.Running || it is FtpServerState.Failed }
        }
        return when (ready) {
            is FtpServerState.Running -> FtpStartResult.Started(ready)
            is FtpServerState.Failed -> FtpStartResult.Failed(ready.error)
            else -> {
                // 超时：服务可能已经半启动但没回报。先判失败再收掉，避免留下一个状态之外、
                // 界面也停不掉的服务；写成 Failed 之后再 stop，服务侧销毁时不会把原因抹成 Stopped。
                val error = FileChannelError.StartFailed(TIMEOUT_DETAIL)
                mutableState.value = FtpServerState.Failed(error)
                launcher.stop()
                FtpStartResult.Failed(error)
            }
        }
    }

    /**
     * [FtpDirectory] → 实际目录。
     *
     * “地图包目录”就是收件箱（`files/inbox`）：电脑传上来的包落在这里，文件抽屉里能直接导入。
     */
    private fun rootDirFor(directory: FtpDirectory): File = when (directory) {
        FtpDirectory.MAP_PACKAGE -> appFiles.inbox
        FtpDirectory.MAP_DATA -> appFiles.data
        FtpDirectory.TRACKS -> appFiles.tracks
        FtpDirectory.LOGS -> appFiles.logs
        FtpDirectory.APP_DATA -> appFiles.filesDir
        FtpDirectory.APP_CACHE -> appFiles.cacheDir
    }

    /**
     * 前台服务里调用：真正启动 MINA。
     *
     * 幂等：服务重建或 onStartCommand 重入时不该再起第二个 MINA 实例（端口会直接冲突）。
     * 只以“有没有存活的服务实例”为准，而不是 [state]——状态可能因为一次失败的启动停在 Failed，
     * 而那时实例本来就不存在。
     */
    suspend fun runServer(): Boolean = serverLock.withLock {
        if (server != null) {
            return@withLock true
        }
        val root = rootDirFor(directory).apply { mkdirs() }
        val config = FtpServerConfig(rootDir = root, port = FtpServerConfig.DEFAULT_PORT)
        val instance = try {
            serverFactory.create(config)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val error = FileChannelError.StartFailed(detailOf(e))
            mutableState.value = FtpServerState.Failed(error)
            return@withLock false
        }
        try {
            withContext(dispatchers.io) { instance.start() }
        } catch (e: CancellationException) {
            // 取消不是启动失败，状态别写成 Failed。但实例可能已经监听上了，
            // 而这一行还没执行到 `server = instance`——不关掉的话再没人持有它，
            // 端口 2222 会一直占着直到进程退出。
            bestEffortStop(instance)
            throw e
        } catch (e: FtpServerStartException) {
            bestEffortStop(instance)
            val error = if (e.portInUse) {
                FileChannelError.PortInUse
            } else {
                FileChannelError.StartFailed(detailOf(e))
            }
            mutableState.value = FtpServerState.Failed(error)
            return@withLock false
        } catch (e: Exception) {
            bestEffortStop(instance)
            mutableState.value = FtpServerState.Failed(FileChannelError.StartFailed(detailOf(e)))
            return@withLock false
        }
        server = instance
        mutableState.value = FtpServerState.Running(
            addresses = localAddresses(),
            port = FtpServerConfig.DEFAULT_PORT,
            startedAtMillis = System.currentTimeMillis(),
        )
        true
    }

    /**
     * 停止：先让系统回收服务，再清本地实例。
     *
     * 状态已经是 [FtpServerState.Stopped] 也照常调一次停止——界面可能先收到失败提示，
     * 服务其实还在（例如超时后系统晚一拍才销毁）。用户主动停止时把 Failed 一并清掉，
     * 界面要回到“可以重新开启”的状态；服务侧自己销毁（[onServiceStopped]）才保留 Failed。
     */
    override suspend fun stop() {
        launcher.stop()
        onServiceStopped()
        if (state.value !is FtpServerState.Stopped) {
            mutableState.value = FtpServerState.Stopped
        }
    }

    /**
     * 前台服务销毁时调用：停 MINA、清实例、状态回 Stopped；可重复调用。
     *
     * 唯一例外是 [FtpServerState.Failed]：如果是启动失败导致服务自杀，
     * 把原因留着比盖成 Stopped 更能解释“为什么没起来”，下次 [start] 会重新置 Starting。
     */
    suspend fun onServiceStopped() {
        serverLock.withLock {
            val instance = server
            server = null
            if (instance != null) {
                bestEffortStop(instance)
            }
            val current = state.value
            if (current is FtpServerState.Starting || current is FtpServerState.Running) {
                mutableState.value = FtpServerState.Stopped
            }
            // Failed 保留原因；Stopped 不必重复写
        }
    }

    override fun localAddresses(): List<String> =
        addressProvider?.invoke() ?: AddressPicker.pick(collectNetworkAddresses())

    /**
     * 地址枚举要等 Wi-Fi 刚连上的那一两秒，所以给一次重试；仍为空才算“没有可用地址”。
     *
     * 只重试一次、不做轮询：用户点“打开 FTP”时网络还没就绪，等 3 秒足够；
     * 一直等下去会让按钮看起来像是卡住了。
     *
     * 枚举网卡是阻塞的系统调用（`NetworkInterface.getNetworkInterfaces()`），必须切到 IO：
     * 调用方是界面点击，`FilesViewModel` 的 scope 是 `Dispatchers.Unconfined`，会就地跑在主线程上。
     */
    private suspend fun hasUsableAddress(): Boolean {
        if (withContext(dispatchers.io) { localAddresses() }.isNotEmpty()) {
            return true
        }
        delay(addressRetryMillis)
        return withContext(dispatchers.io) { localAddresses() }.isNotEmpty()
    }

    /**
     * 系统 6 小时上限回调的业务部分。
     *
     * 前台服务负责 `stopSelf()`，这里只发一次性提示；抽成方法是为了让纯 JVM 单测
     * 能直接验证“超时后用户会看到提示”，而不必真等 6 小时。
     */
    fun handleSystemTimeout() {
        pendingNotice.set(FileChannelNotice.StoppedByTimeout)
    }

    override fun postNotice(notice: FileChannelNotice) {
        pendingNotice.set(notice)
    }

    override fun takeNotice(): FileChannelNotice? = pendingNotice.getAndSet(null)

    /** 采集层只收集原始信息；过滤与排序在 [AddressPicker] 里，便于单测。 */
    private fun collectNetworkAddresses(): List<NetworkAddress> {
        val interfaces = runCatching { NetworkInterface.getNetworkInterfaces() }
            .getOrNull()
            ?.toList()
            .orEmpty()
        return interfaces.flatMap { nif ->
            val isUp = runCatching { nif.isUp }.getOrDefault(false)
            val isLoopback = runCatching { nif.isLoopback }.getOrDefault(true)
            val isVirtual = runCatching { nif.isVirtual }.getOrDefault(true)
            // 虚拟接口与 IPv4 只能在采集层判断：NetworkAddress 里没有这两个信息
            val addresses: List<Inet4Address> = if (isVirtual) {
                emptyList()
            } else {
                runCatching { nif.inetAddresses.toList() }
                    .getOrDefault(emptyList())
                    .filterIsInstance<Inet4Address>()
            }
            addresses.map { address ->
                NetworkAddress(
                    interfaceName = nif.name,
                    hostAddress = address.hostAddress.orEmpty(),
                    isLoopback = isLoopback,
                    isLinkLocal = address.isLinkLocalAddress,
                    isUp = isUp,
                )
            }
        }
    }

    /** 启动失败时尽力关掉半开的实例；关不掉也不该盖住真正的失败原因。 */
    private suspend fun bestEffortStop(instance: FtpsServer) {
        // 这条路径经常发生在协程已被取消的收尾里（服务销毁、启动中被取消）：
        // 用 NonCancellable 包住，否则 stop() 会被直接跳过，MINA 的监听活到进程退出，
        // 之后每次“打开 FTP”都拿到 PortInUse。
        runCatching {
            withContext(NonCancellable + dispatchers.io) { instance.stop() }
        }
    }

    private fun detailOf(error: Throwable): String =
        error.message?.takeIf { it.isNotBlank() } ?: error::class.java.simpleName

    companion object {
        private const val DEFAULT_READY_TIMEOUT_MILLIS = 10_000L
        private const val LAUNCH_DENIED_DETAIL = "系统不允许在后台启动前台服务，请在前台重试"
        private const val TIMEOUT_DETAIL = "服务没有在 10 秒内就绪"

        /** 连上 Wi-Fi 后地址枚举可能慢一拍，等这么久再判“没有可用地址”。 */
        private const val DEFAULT_ADDRESS_RETRY_MILLIS = 3_000L
    }
}

/** 一个 IPv4 地址及其所属接口的原始信息，供 [AddressPicker] 做纯函数处理。 */
data class NetworkAddress(
    val interfaceName: String,
    val hostAddress: String,
    val isLoopback: Boolean,
    val isLinkLocal: Boolean,
    val isUp: Boolean,
)

/**
 * 地址的筛选与排序。
 *
 * 单独抽出来是因为真实枚举 `NetworkInterface` 依赖机器网络状态、没法写稳定单测；
 * 这里完全不碰系统 API，只对采集到的条目做判断。
 */
object AddressPicker {

    private const val GROUP_WIFI = 0
    private const val GROUP_OTHER = 1

    /**
     * 过滤回环/链路本地/未启用，Wi-Fi 段排前，其余按接口名；同一接口内按地址数值排序。
     *
     * 去重按地址：同一地址可能同时挂在多个接口上（热点共享时常见），
     * 保留排序后的第一条——也就是 Wi-Fi 那条，用户更容易认出来。
     */
    fun pick(entries: List<NetworkAddress>): List<String> = entries
        .filter { it.isUp && !it.isLoopback && !it.isLinkLocal && it.hostAddress.isNotBlank() }
        .sortedWith(
            compareBy<NetworkAddress> { if (isWifi(it.interfaceName)) GROUP_WIFI else GROUP_OTHER }
                .thenBy { it.interfaceName.lowercase() }
                .thenBy { ipv4Key(it.hostAddress) },
        )
        .map { it.hostAddress }
        .distinct()

    private fun isWifi(interfaceName: String): Boolean {
        val name = interfaceName.lowercase()
        return name.startsWith("wlan") || name.startsWith("wifi")
    }

    /** 按数值排序：直接比字符串会把 192.168.1.10 排在 192.168.1.2 前面。 */
    private fun ipv4Key(address: String): Long {
        val octets = address.split('.').map { it.toIntOrNull() ?: return Long.MAX_VALUE }
        if (octets.size != 4 || octets.any { it !in 0..255 }) {
            return Long.MAX_VALUE
        }
        return octets.fold(0L) { acc, octet -> (acc shl 8) or octet.toLong() }
    }
}
