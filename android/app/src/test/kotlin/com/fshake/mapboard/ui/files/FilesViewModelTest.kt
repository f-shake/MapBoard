package com.fshake.mapboard.ui.files

import com.fshake.mapboard.R
import com.fshake.mapboard.domain.error.FileChannelError
import com.fshake.mapboard.domain.error.FileChannelNotice
import com.fshake.mapboard.domain.model.FtpServerState
import com.fshake.mapboard.domain.model.InboxFile
import com.fshake.mapboard.domain.model.InboxFileKind
import com.fshake.mapboard.domain.repo.FtpDirectory
import com.fshake.mapboard.domain.repo.FtpServerRepository
import com.fshake.mapboard.domain.repo.FtpStartResult
import com.fshake.mapboard.domain.repo.InboxRepository
import com.fshake.mapboard.service.FtpNotificationPromptStore
import com.fshake.mapboard.ui.UiText
import com.fshake.mapboard.ui.formatBytes
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * FilesViewModel 的状态机：开/关、列表、删除、提示与地址映射。
 *
 * 单测里没有 `Dispatchers.Main`，这也正是 FilesViewModel 用 Unconfined 作用域的原因：
 * `runBlocking` 里直接调公开方法就能拿到最终状态，不必轮询。
 */
class FilesViewModelTest {

    private val ftp = FakeFtpServerRepository()
    private val inbox = FakeInboxRepository()

    private fun viewModel(
        ftp: FtpServerRepository = this.ftp,
        inbox: InboxRepository = this.inbox,
        promptStore: FtpNotificationPromptStore = FakePromptStore(),
    ): FilesViewModel = FilesViewModel(ftp, inbox, promptStore)

    @Test
    fun initialStateIsStoppedWithoutFiles() {
        val vm = viewModel(ftp, inbox)

        val state = vm.state.value
        assertEquals(FtpServerState.Stopped, state.ftp)
        assertTrue(state.addresses.isEmpty())
        assertTrue(state.files.isEmpty())
        assertFalse(state.filesLoading)
        assertFalse(state.busy)
        assertNull(state.message)
        assertNull(state.error)
        assertNull(state.deleteTarget)
        // init 只订阅状态，不拉列表：列表归 onOpened 拉开面板时拉
        assertEquals(0, inbox.listCalls)
    }

    @Test
    fun notificationPromptIsSkippedAfterBeingAsked() {
        val prompt = FakePromptStore(ask = true)
        val vm = viewModel(ftp, inbox, prompt)

        assertTrue(vm.shouldAskNotificationPermission(), "第一次应当请求通知权限")

        vm.markNotificationAsked()

        assertFalse(vm.shouldAskNotificationPermission(), "问过之后不应再自动请求")
        assertEquals(1, prompt.markedCalls)
    }

    @Test
    fun openedPanelTogglesPersistentNotificationDeniedHint() {
        val vm = viewModel(ftp, inbox)

        vm.onOpened(notificationDenied = true)
        assertTrue(vm.state.value.notificationDenied)

        vm.onOpened(notificationDenied = false)
        assertFalse(vm.state.value.notificationDenied, "权限恢复后常驻提示应消失")
    }

    @Test
    fun openPanelMapsAddressesAndTakesNotice() = runBlocking {
        ftp.state.value = FtpServerState.Running(listOf("192.168.0.12"), 2222, 1_700_000_000_000L)
        ftp.localAddressList = listOf("192.168.0.12")
        ftp.postNotice(FileChannelNotice.NotificationDenied)
        val millis = 1_700_000_000_000L
        inbox.files += InboxFile("board.mbmpkg", 2_500_000L, millis, InboxFileKind.PACKAGE)

        val vm = viewModel(ftp, inbox)
        // 订阅到 Running 就该把裸 IP + 端口拼成能照抄的地址
        assertEquals(listOf("192.168.0.12:2222"), vm.state.value.addresses)

        vm.onOpened()

        val state = vm.state.value
        assertEquals(1, state.files.size)
        val row = state.files.single()
        assertEquals("board.mbmpkg", row.name)
        assertEquals(formatBytes(2_500_000L), row.sizeText)
        assertEquals(formatTime(millis), row.timeText)
        assertEquals(2_500_000L, row.sizeBytes)
        assertTrue(row.isPackage)
        assertFalse(state.filesLoading)
        assertEquals(listOf("192.168.0.12:2222"), state.addresses)
        assertEquals(
            UiText.Literal(FileChannelNotice.NotificationDenied.userMessage()),
            state.message,
        )

        // 一次性提示取走一次就没了：再次打开面板不该重复弹
        vm.dismissMessage()
        vm.onOpened()
        assertNull(vm.state.value.message)
    }

    @Test
    fun openPanelKeepsAddressReportedByServiceWhenLocalLookupIsEmpty() = runBlocking {
        ftp.state.value = FtpServerState.Running(listOf("10.0.0.7"), 2121, 1L)
        ftp.localAddressList = emptyList()

        val vm = viewModel(ftp, inbox)
        vm.onOpened()

        assertEquals(listOf("10.0.0.7:2121"), vm.state.value.addresses)
    }

    @Test
    fun startFtpSuccessRefreshesAndClearsBusy() = runBlocking {
        val vm = viewModel(ftp, inbox)
        ftp.startResult = FtpStartResult.Started(FtpServerState.Running(listOf("10.0.0.5"), 2222, 42L))
        inbox.files += InboxFile("a.mbmpkg", 1024L, 0L, InboxFileKind.PACKAGE)

        vm.startFtp()

        val state = vm.state.value
        assertEquals(1, ftp.startCalls)
        assertFalse(state.busy)
        assertTrue(state.ftp is FtpServerState.Running)
        assertEquals(listOf("10.0.0.5:2222"), state.addresses)
        assertNull(state.error)
        assertEquals(1, inbox.listCalls, "启动成功后要拉一次收件箱")
        assertEquals(1, state.files.size)
    }

    @Test
    fun startFtpFailureExposesError() = runBlocking {
        val vm = viewModel(ftp, inbox)
        ftp.startResult = FtpStartResult.Failed(FileChannelError.PortInUse)

        vm.startFtp()

        assertEquals(FileChannelError.PortInUse, vm.state.value.error)
        assertFalse(vm.state.value.busy)
        assertEquals(0, inbox.listCalls)
    }

    @Test
    fun startFtpExceptionBecomesStartFailedError() = runBlocking {
        val vm = viewModel(ftp, inbox)
        ftp.startException = IllegalStateException("服务起不来")

        vm.startFtp()

        assertEquals(FileChannelError.StartFailed("服务起不来"), vm.state.value.error)
        assertFalse(vm.state.value.busy)
    }

    @Test
    fun stopFtpClearsAddressesAndBusy() = runBlocking {
        ftp.state.value = FtpServerState.Running(listOf("192.168.0.12"), 2222, 1L)
        val vm = viewModel(ftp, inbox)
        assertEquals(listOf("192.168.0.12:2222"), vm.state.value.addresses)

        vm.stopFtp()

        val state = vm.state.value
        assertEquals(1, ftp.stopCalls)
        assertFalse(state.busy)
        assertEquals(FtpServerState.Stopped, state.ftp)
        assertTrue(state.addresses.isEmpty(), "服务停了就不该再显示可以连的地址")
    }

    @Test
    fun stopFtpFailureKeepsStateAndOnlyLogs() = runBlocking {
        ftp.state.value = FtpServerState.Running(listOf("192.168.0.12"), 2222, 1L)
        ftp.stopException = IllegalStateException("停不下来")
        val vm = viewModel(ftp, inbox)

        vm.stopFtp()

        // 域层没有“停止失败”的文案键，这里不该自造一句中文；状态会继续显示运行中
        assertFalse(vm.state.value.busy)
        assertNull(vm.state.value.message)
        assertTrue(vm.state.value.ftp is FtpServerState.Running)
    }

    @Test
    fun refreshFailureKeepsPreviousListAndClearsLoading() = runBlocking {
        inbox.files += InboxFile("keep.mbmpkg", 100L, 0L, InboxFileKind.PACKAGE)
        val vm = viewModel(ftp, inbox)
        vm.refresh()
        assertEquals(1, vm.state.value.files.size)

        inbox.listException = IllegalStateException("目录读不了")
        vm.refresh()

        assertEquals(1, vm.state.value.files.size, "读失败不该把已有列表清空")
        assertFalse(vm.state.value.filesLoading, "失败路径也要复位载入标记")
    }

    @Test
    fun confirmDeleteReportsDeletedAndRefreshes() = runBlocking {
        inbox.files += InboxFile("old.mbmpkg", 1000L, 0L, InboxFileKind.PACKAGE)
        val vm = viewModel(ftp, inbox)
        vm.refresh()
        assertEquals(1, vm.state.value.files.size)

        vm.delete("old.mbmpkg")
        assertEquals("old.mbmpkg", vm.state.value.deleteTarget)

        vm.confirmDelete()

        val state = vm.state.value
        assertNull(state.deleteTarget)
        assertTrue(state.files.isEmpty(), "删完要刷新列表")
        assertEquals(listOf("old.mbmpkg"), inbox.deleted)
        val message = state.message
        assertTrue(message is UiText.Res, "删除成功走字符串资源，不拼中文")
        val res = message as UiText.Res
        assertEquals(R.string.files_deleted, res.id)
        assertEquals(listOf("old.mbmpkg"), res.args)
    }

    @Test
    fun confirmDeleteFailureReportsLiteralMessage() = runBlocking {
        inbox.files += InboxFile("gone.mbmpkg", 10L, 0L, InboxFileKind.PACKAGE)
        inbox.deleteResult = false
        val vm = viewModel(ftp, inbox)
        vm.refresh()
        vm.delete("gone.mbmpkg")

        vm.confirmDelete()

        val message = vm.state.value.message
        assertTrue(message is UiText.Literal, "删除失败用领域层文案，不在界面编新句子")
        assertEquals(FileChannelError.FileMissing.userMessage(), (message as UiText.Literal).value)
        assertNull(vm.state.value.deleteTarget)
    }

    @Test
    fun cancelDeleteDropsTarget() = runBlocking {
        val vm = viewModel(ftp, inbox)
        vm.delete("x.mbmpkg")

        vm.cancelDelete()

        assertNull(vm.state.value.deleteTarget)
        assertTrue(inbox.deleted.isEmpty())
    }

    @Test
    fun confirmDeleteWithoutTargetDoesNothing() = runBlocking {
        val vm = viewModel(ftp, inbox)

        vm.confirmDelete()

        assertTrue(inbox.deleted.isEmpty())
        assertEquals(0, inbox.listCalls)
        assertNull(vm.state.value.message)
    }

    @Test
    fun formatTimeUsesGivenZone() {
        val millis = Instant.parse("2025-12-05T02:12:34Z").toEpochMilli()

        assertEquals("12-05 10:12", formatTime(millis, ZoneId.of("Asia/Shanghai")))
        assertEquals("12-05 02:12", formatTime(millis, ZoneOffset.UTC))
        // 跨年那几小时的日期按本地时区算（不能因为 UTC 还是 12-31 就写成 12-31）
        val newYear = Instant.parse("2025-12-31T16:30:00Z").toEpochMilli()
        assertEquals("01-01 00:30", formatTime(newYear, ZoneId.of("Asia/Shanghai")))
    }
}

private class FakeFtpServerRepository : FtpServerRepository {

    override val state = MutableStateFlow<FtpServerState>(FtpServerState.Stopped)

    var startResult: FtpStartResult =
        FtpStartResult.Started(FtpServerState.Running(emptyList(), 2222, 0L))
    var startException: Exception? = null
    var stopException: Exception? = null
    var localAddressList: List<String> = emptyList()
    var startCalls = 0
    var stopCalls = 0

    /** 每次 start 请求的目录，用来断言“界面选的目录真的传下去了”。 */
    val requestedDirectories = mutableListOf<FtpDirectory>()

    private var pendingNotice: FileChannelNotice? = null

    override suspend fun start(directory: FtpDirectory): FtpStartResult {
        startCalls++
        requestedDirectories += directory
        startException?.let { throw it }
        val result = startResult
        // 真实实现会先改状态再返回结果，这里照做，让 ViewModel 的两条路径（订阅与返回值）都走到
        state.value = when (result) {
            is FtpStartResult.Started -> result.state
            is FtpStartResult.Failed -> FtpServerState.Failed(result.error)
        }
        return result
    }

    override suspend fun stop() {
        stopCalls++
        stopException?.let { throw it }
        state.value = FtpServerState.Stopped
    }

    override fun localAddresses(): List<String> = localAddressList

    override fun postNotice(notice: FileChannelNotice) {
        pendingNotice = notice
    }

    override fun takeNotice(): FileChannelNotice? {
        val notice = pendingNotice
        pendingNotice = null
        return notice
    }
}

private class FakeInboxRepository : InboxRepository {

    val files = mutableListOf<InboxFile>()
    val deleted = mutableListOf<String>()
    var deleteResult = true
    var listException: Exception? = null
    var listCalls = 0

    override suspend fun list(): List<InboxFile> {
        listCalls++
        listException?.let { throw it }
        return files.toList()
    }

    override suspend fun delete(name: String): Boolean {
        deleted += name
        if (!deleteResult) {
            return false
        }
        files.removeAll { it.name == name }
        return true
    }
}

private class FakePromptStore(
    var ask: Boolean = false,
) : FtpNotificationPromptStore {

    var markedCalls = 0
    var asked = false

    override fun shouldAsk(): Boolean = ask

    override fun hasAsked(): Boolean = asked

    override fun markAsked() {
        markedCalls++
        asked = true
        ask = false
    }
}
