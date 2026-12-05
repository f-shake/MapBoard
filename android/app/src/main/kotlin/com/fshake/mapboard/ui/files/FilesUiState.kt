package com.fshake.mapboard.ui.files

import com.fshake.mapboard.domain.error.FileChannelError
import com.fshake.mapboard.domain.model.FtpServerState
import com.fshake.mapboard.domain.repo.FtpDirectory
import com.fshake.mapboard.ui.UiText

/**
 * 文件通道抽屉的展示状态。
 *
 * [ftp] 保存服务侧的真实状态（它可能被通知栏的停止动作或系统的 6 小时上限改掉，
 * 不能靠“我点过一次开启”来推断）；[addresses] 只是它的展示形式——领域层给的是
 * 裸 IP 加端口，界面要的是“照抄给电脑”的那一行字符串。
 */
data class FilesUiState(
    val ftp: FtpServerState = FtpServerState.Stopped,
    /** FTP 对外暴露哪个目录（原版的六选一）；运行中界面禁选，换目录只对下一次启动生效。 */
    val ftpDirectory: FtpDirectory = FtpDirectory.MAP_PACKAGE,
    val addresses: List<String> = emptyList(),
    val files: List<InboxRowUi> = emptyList(),
    val filesLoading: Boolean = false,
    val message: UiText? = null,
    val error: FileChannelError? = null,
    val deleteTarget: String? = null,
    val busy: Boolean = false,
    /**
     * 通知权限被关：抽屉顶部常驻一行说明。
     *
     * 与 [message] 分开：一次性提示几秒就消失，而“没有通知栏停止按钮”这件事
     * 在每次打开面板时都需要看到。
     */
    val notificationDenied: Boolean = false,
)

/**
 * 收件箱里一行的展示数据。
 *
 * 文案在 ViewModel 里算好，Compose 侧只负责排版：字节数与时间的口径各只有一处，
 * 换格式时不必满界面找字符串拼接。[sizeBytes] 留原始值只为汇总行
 * （“N 个文件，共 X”）求和，不去反解 [sizeText]。
 */
data class InboxRowUi(
    val name: String,
    val sizeText: String,
    val timeText: String,
    val isPackage: Boolean,
    val sizeBytes: Long,
)
