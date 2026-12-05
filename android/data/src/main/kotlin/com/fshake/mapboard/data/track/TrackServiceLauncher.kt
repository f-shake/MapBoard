package com.fshake.mapboard.data.track

/**
 * 拉起/停止轨迹前台服务。
 *
 * 实现留在 `:app`（与 A3 的 `FtpServiceLauncher` 同构）：只有它知道 Service 类、
 * `startForegroundService` 的调用细节与通知渠道。`:data` 的编排因此不必依赖 Android
 * 组件，单测可以用一个假实现跑完整的“开始 → 记录 → 停止”流程。
 *
 * 接口刻意不带参数：服务名与“开始/续记”的差别由仓储的状态流决定，服务自己读，
 * 否则每次改通知内容都要动这里的签名。
 */
interface TrackServiceLauncher {

    /** 返回 false 表示系统拒绝启动（例如从后台启动前台服务、通知权限被永久拒绝）。 */
    fun start(): Boolean

    /**
     * 停止服务。
     *
     * 只负责撤通知、离开前台；会话定稿与 GPX 生成是仓储的事，所以这里不返回值，
     * 重复调用也必须安全（停止是幂等的）。
     */
    fun stop()
}
