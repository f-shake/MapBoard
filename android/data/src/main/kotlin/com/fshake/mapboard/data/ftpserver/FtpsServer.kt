package com.fshake.mapboard.data.ftpserver

/**
 * 能启停的最小服务端；抽出接口只为让上层在 JVM 单测里换成假的。
 *
 * 上层的仓库与前台服务要在没有真实端口、也不起 MINA 线程的环境里测状态流转，所以这里
 * 只留三个成员；端口、命令表、线程池这些细节都归实现自己管。
 */
interface FtpsServer {
    /** 启动并开始监听；失败抛 [FtpServerStartException]。已经在运行时是空操作。 */
    fun start()

    /** 停止监听。幂等：没启动过、或已经停过，直接返回。 */
    fun stop()

    /** 是否正在监听：`start()` 成功且还没 `stop()`。 */
    val isRunning: Boolean
}

/** 按参数造一个服务端；生产用 [MinaFtpsServer]，测试里给假实现。 */
fun interface FtpsServerFactory {
    fun create(config: FtpServerConfig): FtpsServer
}

/**
 * 启动失败。[portInUse] 用来区分“端口被占用”与其他失败（上层据此选提示文案）。
 *
 * MINA 不会把 `BindException` 原样抛出来，而是先包一层 `FtpServerConfigurationException`，
 * 所以 [MinaFtpsServer] 会顺着 cause 链判断，判定结果只体现在这个标记上。
 */
class FtpServerStartException(
    val portInUse: Boolean,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)
