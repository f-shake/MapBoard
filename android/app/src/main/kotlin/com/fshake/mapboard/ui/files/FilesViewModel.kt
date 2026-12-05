package com.fshake.mapboard.ui.files

import androidx.lifecycle.ViewModel
import com.fshake.mapboard.R
import com.fshake.mapboard.domain.error.FileChannelError
import com.fshake.mapboard.domain.error.FileChannelNotice
import com.fshake.mapboard.domain.model.FtpServerState
import com.fshake.mapboard.domain.model.InboxFile
import com.fshake.mapboard.domain.repo.FtpDirectory
import com.fshake.mapboard.domain.repo.FtpServerRepository
import com.fshake.mapboard.domain.repo.FtpStartResult
import com.fshake.mapboard.domain.repo.InboxRepository
import com.fshake.mapboard.domain.usecase.DeleteInboxFileUseCase
import com.fshake.mapboard.domain.usecase.ListInboxUseCase
import com.fshake.mapboard.domain.usecase.StartFtpUseCase
import com.fshake.mapboard.domain.usecase.StopFtpUseCase
import com.fshake.mapboard.service.FtpNotificationPromptStore
import com.fshake.mapboard.ui.UiText
import com.fshake.mapboard.ui.formatBytes
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * 文件通道：FTP 服务的开关、收件箱列表与删除。
 *
 * 导入不在这里做。导入会整包替换工程（图层、选择、底图、视点全要重来），
 * 那些状态归地图页的 `MapViewModel` 管；本 ViewModel 只持有 FTP 与收件箱，
 * 所以它连 `ProjectRepository` 都不注入，免得出现“两处都能换工程”的写法。
 */
@HiltViewModel
class FilesViewModel @Inject constructor(
    private val ftpRepository: FtpServerRepository,
    private val inboxRepository: InboxRepository,
    private val promptStore: FtpNotificationPromptStore,
) : ViewModel() {

    private val startFtpUseCase = StartFtpUseCase(ftpRepository)
    private val stopFtpUseCase = StopFtpUseCase(ftpRepository)
    private val listInboxUseCase = ListInboxUseCase(inboxRepository)
    private val deleteInboxFileUseCase = DeleteInboxFileUseCase(inboxRepository)

    private val _state = MutableStateFlow(FilesUiState())
    val state: StateFlow<FilesUiState> = _state.asStateFlow()

    /**
     * 协程作用域，不用 `viewModelScope`。
     *
     * `viewModelScope` 的调度器是 `Dispatchers.Main`：本工程没有 kotlinx-coroutines-test，
     * 纯 JVM 单测里主调度器不可用，任何 `launch` 都会直接抛 IllegalStateException，
     * 于是“用假仓储测 ViewModel”这件事根本没法做。这里改用 Unconfined：状态写进
     * StateFlow 本来就线程安全，界面在主线程点按钮时也是就地跑到第一个挂起点，
     * 单测里则整段同步完成，不必轮询等待。生命周期与 viewModelScope 一致——在
     * [onCleared] 里取消。
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    /**
     * 上传中的自动刷新。
     *
     * 面板开着、FTP 也在跑的时候每 [POLL_INTERVAL_MS] 列一次收件箱：文件是另一台机器
     * 往回传的，用户看不到对方进度，只能让列表自己冒出来。FTP 没开时什么都不做——
     * 没有外部写入者，白列目录只会耗电。
     */
    private var pollJob: Job? = null

    init {
        scope.launch {
            ftpRepository.state.collect { ftp -> onFtpState(ftp) }
        }
    }

    /**
     * 面板打开时调用：拉文件列表、取走一次性提示、重取可用地址、开始定时刷新。
     *
     * [notificationDenied] 由宿主传入（ViewModel 不碰权限API）：为 true 时抽屉顶部
     * 常驻一行“通知已关闭”，而不是靠几秒后就消失的 Snackbar。
     */
    fun onOpened(notificationDenied: Boolean = false) {
        _state.update { it.copy(notificationDenied = notificationDenied) }
        loadInbox(silent = false)
        scope.launch { refreshAddresses() }
        ftpRepository.takeNotice()?.let { notice ->
            _state.update { it.copy(message = UiText.Literal(notice.userMessage())) }
        }
        startPolling()
    }

    /** 这次点“打开FTP”要不要先请求通知权限：需要且没问过才问。 */
    fun shouldAskNotificationPermission(): Boolean = promptStore.shouldAsk()

    /** 是否已经问过通知权限（允许或拒绝都算）。 */
    fun hasAskedNotificationPermission(): Boolean = promptStore.hasAsked()

    /** 权限结果回来时记下“问过了”；允许与拒绝都记。 */
    fun markNotificationAsked() {
        promptStore.markAsked()
    }

    /**
     * 面板打开期间权限被授予：常驻提示要立刻消失，不必等关掉再重开抽屉。
     */
    fun onNotificationGranted() {
        _state.update { it.copy(notificationDenied = false) }
    }

    /** 面板关闭时调用：停掉定时刷新。 */
    fun onClosed() {
        pollJob?.cancel()
        pollJob = null
    }

    private fun startPolling() {
        if (pollJob?.isActive == true) {
            return
        }
        pollJob = scope.launch {
            while (isActive) {
                delay(POLL_INTERVAL_MS)
                if (_state.value.ftp is FtpServerState.Running) {
                    // 静默刷新：定时刷新不该让刷新按钮每 1.5 s 闪一次加载态
                    loadInbox(silent = true)
                }
            }
        }
    }

    /**
     * 换 FTP 对外目录。
     *
     * 运行中直接忽略：服务已经按旧目录起步了，改状态只会让界面显示一个和实际不符的选项
     * （界面那边同时把整组单选禁掉）。
     */
    fun selectFtpDirectory(directory: FtpDirectory) {
        if (_state.value.ftp is FtpServerState.Running) {
            return
        }
        _state.update { it.copy(ftpDirectory = directory) }
    }

    fun startFtp() {
        if (_state.value.busy) {
            return
        }
        scope.launch {
            _state.update { it.copy(busy = true) }
            val result = try {
                startFtpUseCase.run(_state.value.ftpDirectory)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(busy = false, error = FileChannelError.StartFailed(e.message.orEmpty()))
                }
                return@launch
            }
            when (result) {
                is FtpStartResult.Started -> {
                    _state.update { it.copy(busy = false) }
                    refresh()
                }

                is FtpStartResult.Failed -> {
                    _state.update { it.copy(busy = false, error = result.error) }
                }
            }
        }
    }

    fun stopFtp() {
        if (_state.value.busy) {
            return
        }
        scope.launch {
            _state.update { it.copy(busy = true) }
            try {
                stopFtpUseCase.run()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 停不下来时没有可用的文案键：域层的 FileChannelError 没有“停止失败”，
                // 在这里自造一句中文等于绕开 strings.xml。界面会跟着 state 继续显示
                // “运行中”，用户能看出服务还在跑，所以只记日志。
                Timber.w(e, "停止 FTP 失败")
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    /** 手动刷新（按钮、导入/删除之后、定时轮询都走这里）。 */
    fun refresh() {
        loadInbox(silent = false)
    }

    private fun loadInbox(silent: Boolean) {
        scope.launch {
            if (!silent) {
                _state.update { it.copy(filesLoading = true) }
            }
            try {
                val rows = listInboxUseCase.run().map { it.toRow() }
                _state.update { it.copy(files = rows) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 读目录失败（权限、存储被拔掉）不该把上一次的列表清空：
                // 空列表会被界面读成“收件箱是空的”，与事实不符
                Timber.w(e, "读取收件箱失败")
            } finally {
                // 空列表与异常两条路径都必须复位，否则刷新按钮会一直灰着
                if (!silent) {
                    _state.update { it.copy(filesLoading = false) }
                }
            }
        }
    }

    fun delete(name: String) {
        _state.update { it.copy(deleteTarget = name) }
    }

    fun confirmDelete() {
        val name = _state.value.deleteTarget ?: return
        scope.launch {
            val error = try {
                deleteInboxFileUseCase.run(name)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                FileChannelError.DeleteFailed(name, e.message.orEmpty())
            }
            _state.update {
                it.copy(
                    message = if (error == null) {
                        UiText.Res(R.string.files_deleted, listOf(name))
                    } else {
                        UiText.Literal(error.userMessage())
                    },
                )
            }
            refresh()
            _state.update { it.copy(deleteTarget = null) }
        }
    }

    fun cancelDelete() {
        _state.update { it.copy(deleteTarget = null) }
    }

    fun dismissMessage() {
        _state.update { it.copy(message = null) }
    }

    fun dismissError() {
        _state.update { it.copy(error = null) }
    }

    /**
     * 通知权限被拒：服务照常起来，但通知栏里没有停止按钮。
     *
     * 由宿主在权限回调里调用——ViewModel 不碰 Activity 与权限 API，
     * 而“被拒了要说一声”属于流程的一部分，不能因为权限是宿主拿的就静默。
     */
    fun onNotificationDenied() {
        _state.update { it.copy(message = UiText.Literal(FileChannelNotice.NotificationDenied.userMessage())) }
    }

    override fun onCleared() {
        super.onCleared()
        scope.cancel()
    }

    private fun onFtpState(ftp: FtpServerState) {
        _state.update { current ->
            when (ftp) {
                is FtpServerState.Running -> current.copy(
                    ftp = ftp,
                    addresses = ftp.addresses.map { endpointOf(it, ftp.port) },
                )

                is FtpServerState.Failed -> current.copy(ftp = ftp, error = ftp.error, busy = false)

                // 停下或正在启动时没有可连的地址：留着上一次的会让用户把文件传到没人监听的端口
                else -> current.copy(ftp = ftp, addresses = emptyList())
            }
        }
    }

    /**
     * 重取地址。
     *
     * 服务侧只在启动那刻算过一次地址，面板却可能是断网时打开的：Wi-Fi 后来连上，
     * 地址就该出现。取不到时沿用状态里那份，别把已有地址抹掉。
     *
     * 枚举网卡是阻塞的系统调用（`NetworkInterface.getNetworkInterfaces()`），所以放到 IO 上跑：
     * 调用方是抽屉入场那一帧的 `LaunchedEffect`，压在主线程上会卡动画。
     */
    private suspend fun refreshAddresses() {
        val running = _state.value.ftp as? FtpServerState.Running ?: return
        val ips = withContext(Dispatchers.IO) { ftpRepository.localAddresses() }
        if (ips.isEmpty()) {
            return
        }
        _state.update { current ->
            // 等待期间服务可能已经停了：只用“还在跑”的最新状态，别把地址写回已停的服务上
            val latest = current.ftp as? FtpServerState.Running ?: return@update current
            current.copy(addresses = ips.map { endpointOf(it, latest.port) })
        }
    }

    private fun InboxFile.toRow(): InboxRowUi = InboxRowUi(
        name = name,
        sizeText = formatBytes(sizeBytes),
        timeText = formatTime(modifiedAtMillis),
        isPackage = isPackage,
        sizeBytes = sizeBytes,
    )

    private companion object {
        /** 上传中的自动刷新间隔：1.5 s 够快看出“文件刚传上来”，又不至于把列目录当负载。 */
        const val POLL_INTERVAL_MS = 1_500L
    }
}

/**
 * 收件箱行的修改时间：“12-05 10:12”。
 *
 * 时间按设备时区显示（用户对照的是自己手表上的时间），[zone] 可以注入正是为了让
 * 单测不依赖跑测试那台机器的时区。不显示年份：收件箱里的文件都是刚上传的，
 * 省下的宽度留给文件名。
 */
fun formatTime(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    TIME_FORMATTER.withZone(zone).format(Instant.ofEpochMilli(millis))

private val TIME_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.US)

/**
 * 领域层给的是裸 IP，端口在 [FtpServerState.Running.port] 上；万一哪天地址里
 * 已经带了端口，不要再拼一次 “1.2.3.4:2222:2222”。
 */
private fun endpointOf(address: String, port: Int): String =
    if (address.endsWith(":$port")) address else "$address:$port"
