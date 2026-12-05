package com.fshake.mapboard.domain.repo

import com.fshake.mapboard.domain.error.FileChannelError
import com.fshake.mapboard.domain.error.FileChannelNotice
import com.fshake.mapboard.domain.model.FtpServerState
import com.fshake.mapboard.domain.model.InboxFile
import kotlinx.coroutines.flow.StateFlow

/** 启动 FTP 的结果：成功一定带 [FtpServerState.Running]，失败一定带原因。 */
sealed interface FtpStartResult {
    data class Started(val state: FtpServerState.Running) : FtpStartResult
    data class Failed(val error: FileChannelError) : FtpStartResult
}

/**
 * FTP 服务的根目录：原版（`MapBoard.MAUI/Views/FtpView.xaml`）那六个单选项。
 *
 * 领域层只给“哪一类”，具体路径由 `:data` 映射：`files/` 下的目录布局是数据层的事。
 * 默认 [MAP_PACKAGE]（原版默认选中的也是它），传文件进来就能直接导入。
 */
enum class FtpDirectory {
    MAP_PACKAGE,
    MAP_DATA,
    TRACKS,
    LOGS,
    APP_DATA,
    APP_CACHE,
}

/**
 * FTP 服务的控制面。
 *
 * 界面订阅 [state]，不自己维护“开没开”：服务可能在别处被停掉
 * （通知栏的停止动作、系统 6 小时上限、进程被杀），界面必须跟着实际状态走。
 */
interface FtpServerRepository {

    val state: StateFlow<FtpServerState>

    /**
     * 拉起前台服务并等它真正监听；失败时状态变 [FtpServerState.Failed]。
     *
     * 换了目录只对**下一次启动**生效：服务运行中不给换（原版也是把整组单选禁掉的）。
     */
    suspend fun start(directory: FtpDirectory = FtpDirectory.MAP_PACKAGE): FtpStartResult

    /** 停服务并释放锁；已经停了就是空操作。 */
    suspend fun stop()

    /** 本机可用的 IPv4 地址：Wi-Fi 段在前，过滤回环与链路本地。 */
    fun localAddresses(): List<String>

    /** 服务侧上报一次性提示（只有最近一条会保留）。 */
    fun postNotice(notice: FileChannelNotice)

    /** 取走一次性提示；没有就返回 null。取一次之后不再返回。 */
    fun takeNotice(): FileChannelNotice?
}

/**
 * 收件箱（FTP 根目录，`files/inbox`）的读取。
 *
 * 只回答“看得到什么、删得掉什么”；把文件变成工程是 [ProjectRepository] 的事。
 */
interface InboxRepository {

    /** 直接子项，按修改时间倒序；目录不存在时返回空列表（首次进入就是空状态）。 */
    suspend fun list(): List<InboxFile>

    /** 删除同名文件；返回 false 表示文件本来就不在（界面提示刷新）。 */
    suspend fun delete(name: String): Boolean
}
