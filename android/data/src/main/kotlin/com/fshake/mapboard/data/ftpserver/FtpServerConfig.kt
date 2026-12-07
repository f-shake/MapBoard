package com.fshake.mapboard.data.ftpserver

import java.io.File

/**
 * FTP 服务端的运行参数。
 *
 * [rootDir] 同时是匿名用户的 home 目录。MINA 把 home 当作虚拟根 `/`，所有路径都相对它
 * 解析并做越界检查；设错（例如设成 `/` 或存储卡根目录）等于把整台设备的存储暴露给同一
 * 个局域网里的任何设备，所以这里不给默认值，只能由上层显式传进来。
 */
data class FtpServerConfig(
    val rootDir: File,
    val port: Int = DEFAULT_PORT,
) {
    companion object {
        /** 与桌面端“一键导出到 FTP”的默认端口一致，改动要两边一起改。 */
        const val DEFAULT_PORT: Int = 2222

        /**
         * 允许的命令名（大写）。不在这里的命令不注册，MINA 会回 502。
         *
         * 用白名单而不是黑名单：MINA 默认带的命令里有建目录、改名、追加这类没有界面入口的
         * 动作，多开一个就多一分被局域网内其他人利用的面；而黑名单会随 MINA 升级新增命令
         * 悄悄失效，白名单不会。
         *
         * [RETR] 必须在里面：对外目录除了收件箱，还可以选日志、轨迹、地图数据——那些目录
         * 就是给电脑“取走”用的。2026-12-07 用户从日志目录拉 mapboard.log 时撞到 502，
         * 原因正是这一条漏了；界面文案“只能读写下面选中的目录”与它矛盾。
         *
         * 保留 PASV/EPSV 是因为 FluentFTP（桌面端用的客户端）默认走被动模式，保留 PORT
         * 是为了让显式主动模式的客户端也能用。
         */
        val ALLOWED_COMMANDS: Set<String> = setOf(
            "USER", "PASS", "QUIT", "NOOP", "FEAT", "OPTS",
            "SYST", "TYPE", "PWD", "CWD", "CDUP",
            "SIZE", "MDTM", "REST",
            "EPSV", "PASV", "PORT",
            "LIST", "NLST", "MLSD", "MLST",
            "STOR", "RETR", "DELE", "ABOR",
        )
    }
}
