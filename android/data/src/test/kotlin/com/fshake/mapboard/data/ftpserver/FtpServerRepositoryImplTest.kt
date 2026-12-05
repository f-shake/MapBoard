package com.fshake.mapboard.data.ftpserver

import com.fshake.mapboard.data.AppFiles
import com.fshake.mapboard.domain.AppDispatchers
import com.fshake.mapboard.domain.error.FileChannelError
import com.fshake.mapboard.domain.error.FileChannelNotice
import com.fshake.mapboard.domain.model.FtpServerState
import com.fshake.mapboard.domain.repo.FtpStartResult
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/**
 * FTP 状态机的纯 JVM 单测：服务端与前台服务都用假实现，只验证状态迁移。
 *
 * 超时不用 `kotlinx-coroutines-test`（`:data` 的测试依赖里没有它），
 * 而是把等待上限缩到 50 ms 走真实时间——50 ms 的等待对单测可以接受，
 * 也不必为了虚拟时间再往构建脚本里加一条依赖。
 */
class FtpServerRepositoryImplTest {

    @TempDir
    lateinit var filesDir: File

    private val appFiles: AppFiles by lazy { AppFiles(filesDir).apply { ensureDirectories() } }

    @Test
    fun startBecomesRunningWhenServiceReportsReady() = runBlocking {
        val launcher = FakeLauncher()
        val server = FakeFtpsServer()
        val repository = repository(launcher = launcher, server = server)

        // start() 会一直等到服务回执，所以先把它挂起，等状态真的进了 Starting，
        // 再从“服务线程”那一侧跑 runServer；只靠 yield 会依赖调度顺序
        val pending = async { repository.start() }
        repository.state.first { it is FtpServerState.Starting }
        assertTrue(repository.runServer(), "MINA 应该启动成功")
        val result = pending.await()

        val running = repository.state.value as FtpServerState.Running
        assertEquals(FtpStartResult.Started(running), result)
        assertEquals(FtpServerConfig.DEFAULT_PORT, running.port)
        assertEquals(repository.localAddresses(), running.addresses)
        assertTrue(running.startedAtMillis > 0L)
        assertEquals(1, server.startCalls)
        assertEquals(1, launcher.startCalls)
    }

    @Test
    fun startFailsImmediatelyWhenLauncherDenies() = runBlocking {
        val launcher = FakeLauncher(accept = false)
        val repository = repository(launcher = launcher)

        val result = repository.start()

        val expected = FileChannelError.StartFailed("系统不允许在后台启动前台服务，请在前台重试")
        assertEquals(FtpStartResult.Failed(expected), result)
        assertEquals(FtpServerState.Failed(expected), repository.state.value)
    }

    @Test
    fun startTimesOutAndStopsServiceWhenNeverReady() = runBlocking {
        val launcher = FakeLauncher()
        val repository = repository(launcher = launcher, readyTimeoutMillis = 50L)

        val result = repository.start()

        val failed = result as FtpStartResult.Failed
        assertTrue(failed.error is FileChannelError.StartFailed, "超时应该是 StartFailed")
        assertTrue(repository.state.value is FtpServerState.Failed)
        assertEquals(1, launcher.stopCalls, "超时后必须把服务收掉，否则会留下界面停不掉的服务")
    }

    @Test
    fun portInUseMapsToPortInUseError() = runBlocking {
        val server = FakeFtpsServer().apply {
            failure = FtpServerStartException(portInUse = true, message = "address already in use")
        }
        val repository = repository(server = server)

        assertFalse(repository.runServer())

        assertEquals(FtpServerState.Failed(FileChannelError.PortInUse), repository.state.value)
    }

    @Test
    fun otherStartFailureMapsToStartFailedWithDetail() = runBlocking {
        val server = FakeFtpsServer().apply {
            failure = FtpServerStartException(portInUse = false, message = "bind failed")
        }
        val repository = repository(server = server)

        assertFalse(repository.runServer())

        assertEquals(
            FtpServerState.Failed(FileChannelError.StartFailed("bind failed")),
            repository.state.value,
        )
    }

    @Test
    fun runServerIsIdempotent() = runBlocking {
        val server = FakeFtpsServer()
        val factory = FakeFtpsServerFactory(server)
        val repository = repository(server = server, factory = factory)

        assertTrue(repository.runServer())
        assertTrue(repository.runServer(), "重复调用应直接返回 true")

        assertEquals(1, factory.created, "重复调用不能再造第二个 MINA 实例")
        assertEquals(1, server.startCalls)
        assertEquals(FtpServerConfig.DEFAULT_PORT, factory.lastConfig?.port)
        assertEquals(appFiles.inbox, factory.lastConfig?.rootDir)
    }

    @Test
    fun stopReturnsToStoppedAndStopsBothLayers() = runBlocking {
        val launcher = FakeLauncher()
        val server = FakeFtpsServer()
        val repository = repository(launcher = launcher, server = server)
        assertTrue(repository.runServer())

        repository.stop()

        assertEquals(FtpServerState.Stopped, repository.state.value)
        assertEquals(1, launcher.stopCalls)
        assertEquals(1, server.stopCalls)
    }

    @Test
    fun repeatedServiceStopIsSafe() = runBlocking {
        val repository = repository()
        assertTrue(repository.runServer())

        repository.onServiceStopped()
        repository.onServiceStopped()

        assertEquals(FtpServerState.Stopped, repository.state.value)
    }

    @Test
    fun serviceStopKeepsFailureReason() = runBlocking {
        val server = FakeFtpsServer().apply {
            failure = FtpServerStartException(portInUse = true, message = "in use")
        }
        val repository = repository(server = server)
        assertFalse(repository.runServer())

        repository.onServiceStopped()

        assertEquals(
            FtpServerState.Failed(FileChannelError.PortInUse),
            repository.state.value,
            "启动失败后的销毁不该把原因抹成 Stopped",
        )
    }

    @Test
    fun startWithoutAddressFailsBeforeLaunchingService() = runBlocking {
        val launcher = FakeLauncher()
        val repository = repository(launcher = launcher, addressProvider = { emptyList() })

        val result = repository.start()

        assertEquals(FtpStartResult.Failed(FileChannelError.NoAddress), result)
        assertEquals(FtpServerState.Failed(FileChannelError.NoAddress), repository.state.value)
        assertEquals(0, launcher.startCalls, "没有可用地址时不该拉起前台服务")
    }

    @Test
    fun cancelledStartStillStopsTheHalfOpenServer() = runBlocking {
        val server = FakeFtpsServer()
        val repository = repository(server = server)

        // 服务销毁时启动协程可能已经被取消；此时实例可能已经监听上了，收尾仍必须关掉它
        val job = launch {
            cancel()
            repository.runServer()
        }
        job.join()

        assertEquals(1, server.stopCalls, "启动被取消时也必须关掉半开的实例，否则端口一直占着")
    }

    @Test
    fun systemTimeoutPostsNotice() {
        val repository = repository()

        repository.handleSystemTimeout()

        assertEquals(FileChannelNotice.StoppedByTimeout, repository.takeNotice())
        assertNull(repository.takeNotice(), "同一条提示只能取走一次")
    }

    @Test
    fun noticeIsKeptOnlyOnceAndLatestWins() {
        val repository = repository()

        repository.postNotice(FileChannelNotice.NotificationDenied)
        repository.postNotice(FileChannelNotice.StoppedByTimeout)

        assertEquals(FileChannelNotice.StoppedByTimeout, repository.takeNotice())
        assertNull(repository.takeNotice(), "同一条提示不能被取走两次")
    }

    @Test
    fun pickFiltersLoopbackLinkLocalAndDownInterfaces() {
        val picked = AddressPicker.pick(
            listOf(
                NetworkAddress("wlan0", "192.168.1.5", isLoopback = false, isLinkLocal = false, isUp = true),
                NetworkAddress("lo", "127.0.0.1", isLoopback = true, isLinkLocal = false, isUp = true),
                NetworkAddress("wlan1", "169.254.1.2", isLoopback = false, isLinkLocal = true, isUp = true),
                NetworkAddress("eth0", "10.0.0.7", isLoopback = false, isLinkLocal = false, isUp = false),
            ),
        )

        assertEquals(listOf("192.168.1.5"), picked)
    }

    @Test
    fun pickPutsWifiFirstThenSortsByInterfaceName() {
        val picked = AddressPicker.pick(
            listOf(
                NetworkAddress("eth0", "10.0.0.2", isLoopback = false, isLinkLocal = false, isUp = true),
                NetworkAddress("wlan0", "192.168.1.8", isLoopback = false, isLinkLocal = false, isUp = true),
                NetworkAddress("ap0", "172.16.0.1", isLoopback = false, isLinkLocal = false, isUp = true),
            ),
        )

        assertEquals(listOf("192.168.1.8", "172.16.0.1", "10.0.0.2"), picked)
    }

    @Test
    fun pickSortsAddressesNumericallyWithinInterface() {
        val picked = AddressPicker.pick(
            listOf(
                NetworkAddress("wlan0", "192.168.1.10", isLoopback = false, isLinkLocal = false, isUp = true),
                NetworkAddress("wlan0", "192.168.1.2", isLoopback = false, isLinkLocal = false, isUp = true),
            ),
        )

        assertEquals(listOf("192.168.1.2", "192.168.1.10"), picked)
    }

    @Test
    fun pickDeduplicatesSameAddress() {
        val picked = AddressPicker.pick(
            listOf(
                NetworkAddress("eth0", "192.168.1.5", isLoopback = false, isLinkLocal = false, isUp = true),
                NetworkAddress("wlan0", "192.168.1.5", isLoopback = false, isLinkLocal = false, isUp = true),
            ),
        )

        assertEquals(listOf("192.168.1.5"), picked)
    }

    private fun repository(
        launcher: FakeLauncher = FakeLauncher(),
        server: FakeFtpsServer = FakeFtpsServer(),
        factory: FakeFtpsServerFactory = FakeFtpsServerFactory(server),
        readyTimeoutMillis: Long = 5_000L,
        addressProvider: () -> List<String> = { listOf(TEST_ADDRESS) },
        addressRetryMillis: Long = 10L,
    ): FtpServerRepositoryImpl =
        FtpServerRepositoryImpl(
            appFiles,
            launcher,
            factory,
            testDispatchers(),
            readyTimeoutMillis,
            addressProvider,
            addressRetryMillis,
        )

    /**
     * 纯 JVM 里没有 Android 主线程，`AppDispatchers` 的默认 main 会去摸 Looper，
     * 所以三个调度器都显式给 Unconfined。
     */
    private fun testDispatchers() = AppDispatchers(
        io = Dispatchers.Unconfined,
        default = Dispatchers.Unconfined,
        main = Dispatchers.Unconfined,
    )

    private companion object {
        /** 单测不依赖跑测试那台机器的网卡：地址由构造器注入。 */
        const val TEST_ADDRESS = "192.168.1.5"
    }
}

private class FakeLauncher(private val accept: Boolean = true) : FtpServiceLauncher {
    var startCalls = 0
    var stopCalls = 0

    override fun start(): Boolean {
        startCalls++
        return accept
    }

    override fun stop() {
        stopCalls++
    }
}

private class FakeFtpsServer : FtpsServer {
    var startCalls = 0
    var stopCalls = 0
    var failure: Throwable? = null

    override var isRunning: Boolean = false

    override fun start() {
        startCalls++
        failure?.let { throw it }
        isRunning = true
    }

    override fun stop() {
        stopCalls++
        isRunning = false
    }
}

private class FakeFtpsServerFactory(private val server: FakeFtpsServer) : FtpsServerFactory {
    var created = 0
    var lastConfig: FtpServerConfig? = null

    override fun create(config: FtpServerConfig): FtpsServer {
        created++
        lastConfig = config
        return server
    }
}
