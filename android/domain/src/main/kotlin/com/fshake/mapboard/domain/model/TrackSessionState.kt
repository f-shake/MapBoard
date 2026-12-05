package com.fshake.mapboard.domain.model

/**
 * 记录会话的对外状态。
 *
 * 界面只认这三态：按钮文案、浮条、统计区全由它推导。服务可能在别处被停
 * （通知栏、系统超时），所以不能靠“我点过一次开始”判断当前是否在记录。
 */
sealed interface TrackSessionState {

    data object Idle : TrackSessionState

    /** 正在记录；[resumed] 为真表示这是从“未结束会话”续记上来的。 */
    data class Recording(val session: TrackSession, val resumed: Boolean) : TrackSessionState

    /**
     * 已请求停止、正在收尾（落统计 + 生成 GPX）。
     *
     * 单独一态是为了让按钮立刻禁用：收尾要写文件，重复点停止会生成两次。
     */
    data object Stopping : TrackSessionState
}
