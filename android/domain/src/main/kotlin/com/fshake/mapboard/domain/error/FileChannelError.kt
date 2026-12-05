package com.fshake.mapboard.domain.error

/**
 * 文件通道（FTP 服务 + 收件箱）的失败，以及给用户看的中文文案。
 *
 * 与 [ProjectError] 分开：这一类的失败都发生在“把文件搬进工程”之前，
 * 文案里不该出现“原来的工程还在”这种导入语义。
 */
sealed interface FileChannelError {

    fun userMessage(): String

    data object PortInUse : FileChannelError {
        override fun userMessage() = "FTP 启动失败：端口 2222 已被占用"
    }

    data class StartFailed(val detail: String) : FileChannelError {
        override fun userMessage() = if (detail.isBlank()) "FTP 启动失败" else "FTP 启动失败：$detail"
    }

    /**
     * 服务起来了但没有可用地址（没连 Wi-Fi / 只有回环）。
     *
     * 目前没有生产者：FTP 服务端的地址枚举在 A3.1 重做，届时由 `FtpServerRepositoryImpl`
     * 在枚举结果为空时报它（现在的实现是带着空地址进 `Running`）。
     */
    data object NoAddress : FileChannelError {
        override fun userMessage() = "FTP 已开启，但没有可用的网络地址：请先连接 Wi-Fi"
    }

    data class DeleteFailed(val name: String, val detail: String) : FileChannelError {
        override fun userMessage() =
            if (detail.isBlank()) "删除失败：$name" else "删除失败：$detail"
    }

    /** 收件箱里已经没有这个文件了（别处删掉、或上传方撤回）。 */
    data object FileMissing : FileChannelError {
        override fun userMessage() = "删除失败：这个文件已经不在收件箱里了"
    }
}

/**
 * 一次性提示：不是失败，但用户需要知道。
 *
 * 用 `takeNotice()` 取走，取一次就没了——同一个提示不该在每次进面板时重复弹。
 */
sealed interface FileChannelNotice {

    fun userMessage(): String

    /** 前台服务撞上系统 6 小时上限被停。 */
    data object StoppedByTimeout : FileChannelNotice {
        override fun userMessage() = "FTP 已自动停止（系统限制前台服务最长 6 小时）"
    }

    /** 通知权限被拒：服务照常跑，但通知栏里没有停止按钮。 */
    data object NotificationDenied : FileChannelNotice {
        override fun userMessage() = "通知被关闭：FTP 仍会运行，但通知栏里不会出现停止按钮，请回到文件通道停止"
    }
}
