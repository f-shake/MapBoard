package com.fshake.mapboard.data.ftpserver

/**
 * 拉起/停止 FTP 前台服务。
 *
 * 实现放在 `:app`：只有它知道 `Service` 类与 `startForegroundService` 的调用细节，
 * 所以在 `:data` 只留这个接口。状态机因此不直接依赖 Android 组件，
 * 单测可以用假实现跑完整的启动/超时/停止流程。
 */
interface FtpServiceLauncher {

    /** 返回 false 表示系统拒绝启动（例如从后台启动前台服务）。 */
    fun start(): Boolean

    fun stop()
}
