package com.fshake.mapboard.domain.model

import com.fshake.mapboard.domain.error.FileChannelError

/**
 * FTP 服务的对外状态。
 *
 * 界面只认这四个：按钮文案、地址区、失败提示全部由它推导。
 * 服务可能在别处被停掉（通知栏、6 小时超时），所以不能靠“我点过一次”判断。
 */
sealed interface FtpServerState {

    data object Stopped : FtpServerState

    /** 已拉起服务、等它真正监听；这期间按钮要禁用，避免连点两次。 */
    data object Starting : FtpServerState

    /**
     * 正在监听。[addresses] 可能为空（还没连网），此时界面提示“没有可用的网络地址”，
     * 但服务本身是好的，连上网即可用。
     */
    data class Running(
        val addresses: List<String>,
        val port: Int,
        val startedAtMillis: Long,
    ) : FtpServerState

    data class Failed(val error: FileChannelError) : FtpServerState
}
