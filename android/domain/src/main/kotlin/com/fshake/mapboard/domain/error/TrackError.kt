package com.fshake.mapboard.domain.error

/**
 * 轨迹功能的失败，以及给用户看的中文文案。
 *
 * 与 [ProjectError]、[FileChannelError] 分开：轨迹的失败大多与“权限 / 定位 / 本地库”
 * 有关，和导入、FTP 的语义没有交集，混在一起会让文案说错话。
 */
sealed interface TrackError {

    fun userMessage(): String

    /** 只有“大致位置”（FINE 未授予）。必须引导去设置，不能“假装在记录”。 */
    data object FinePermissionMissing : TrackError {
        override fun userMessage() =
            "需要“精确位置”权限才能记录轨迹。请在系统设置里把定位权限改为“精确”，或重新授权。"
    }

    /** 定位总开关关闭（所有 provider 都被禁用）。 */
    data object LocationServicesOff : TrackError {
        override fun userMessage() = "定位服务已关闭，请先在系统设置里打开定位。"
    }

    /** 设备上没有任何 provider（极罕见：模拟器被删掉了 gps/network）。 */
    data object NoLocationProvider : TrackError {
        override fun userMessage() = "这台设备没有可用的定位服务，无法记录轨迹。"
    }

    /** 前台服务起不来（后台启动限制、系统拒绝）。 */
    data object ServiceStartFailed : TrackError {
        override fun userMessage() = "轨迹服务启动失败，请重试。"
    }

    data class DatabaseFailed(val detail: String) : TrackError {
        override fun userMessage() =
            if (detail.isBlank()) "轨迹数据库不可用" else "轨迹数据库不可用：$detail"
    }

    /**
     * 停止时点数不足（0 或 1）。
     *
     * 不是“失败”：会话已经定稿、数据在库里，只是没有生成文件——一个点连不成一条轨迹，
     * 生成出来的 GPX 只会是一份空文件，被列表当成正常轨迹更糟。
     */
    data object NothingRecorded : TrackError {
        override fun userMessage() = "没有记录到位置，这次没有生成轨迹文件。"
    }

    data class ExportFailed(val detail: String) : TrackError {
        override fun userMessage() = if (detail.isBlank()) "导出失败" else "导出失败：$detail"
    }

    data class LoadFailed(val detail: String) : TrackError {
        override fun userMessage() = if (detail.isBlank()) "这条轨迹无法读取" else "这条轨迹无法读取：$detail"
    }

    /** 要续记的会话已经不在了（别处删掉、库被重建）。 */
    data object LeftoverMissing : TrackError {
        override fun userMessage() = "这条轨迹已经不存在了。"
    }

    /**
     * 库里已经有一条未结束的会话。
     *
     * 保底：同一时间只允许一条 `recording` 会话（§6.6）。界面在“启动瞬间列表还没读完”
     * 或“读列表失败过”时可能不知道有遗留会话，这时必须由仓储挡住，不能建出第二条。
     */
    data class LeftoverExists(val name: String) : TrackError {
        override fun userMessage() = if (name.isBlank()) {
            "还有一条未结束的轨迹，请先继续它或结束它。"
        } else {
            "还有一条未结束的轨迹（$name），请先继续它或结束它。"
        }
    }
}

/**
 * 一次性提示：不是失败，但用户需要知道。
 *
 * 走 Snackbar，取一次就没了——同一个提示不该每次进面板都重弹。
 */
sealed interface TrackNotice {

    fun userMessage(): String

    /** 前台服务撞上系统的运行时长上限被停。 */
    data object StoppedByTimeout : TrackNotice {
        override fun userMessage() = "轨迹记录已停止：系统限制前台服务的运行时长。"
    }

    /** 通知权限被拒：记录照常，但看不到常驻通知与“停止”按钮。 */
    data object NotificationDenied : TrackNotice {
        override fun userMessage() = "未允许通知：轨迹仍会继续记录，但看不到常驻通知。"
    }

    data object Hidden : TrackNotice {
        override fun userMessage() = "已隐藏轨迹线"
    }

    data object Exported : TrackNotice {
        override fun userMessage() = "已导出"
    }

    /** 会话在库里，但 GPX 没生成成功（磁盘满等）；面板会给“重试生成”。 */
    data object GpxPending : TrackNotice {
        override fun userMessage() = "轨迹已保存在库里，文件生成失败，可在列表里重试"
    }

    /**
     * 记录途中库写不进去了（磁盘满、库损坏）。
     *
     * 记录已经由发布方停下；界面按对话框呈现（E11），因为它需要用户处理，不是看一眼就过去的提示。
     */
    data class DatabaseFailed(val detail: String) : TrackNotice {
        override fun userMessage() =
            if (detail.isBlank()) "轨迹数据库不可用" else "轨迹数据库不可用：$detail"
    }

    /**
     * 库文件损坏，已删库重建。
     *
     * 必须说出来：列表里的历史轨迹会“凭空消失”，而 `tracks/` 下的 GPX 文件其实还在。
     */
    data object DatabaseReset : TrackNotice {
        override fun userMessage() =
            "轨迹库文件损坏，已重建；之前的轨迹不在列表里了（GPX 文件仍保存在 tracks 目录）。"
    }

    /**
     * 记录途中“精确位置”权限被收回，前台服务起不来，记录已停止。
     *
     * 不提示的话界面只会看到“记录中 → 未记录”，用户不知道是自己改了权限（E10）。
     */
    data object PermissionRevoked : TrackNotice {
        override fun userMessage() = "“精确位置”权限被收回，记录已停止。请重新授权后再开始。"
    }
}
