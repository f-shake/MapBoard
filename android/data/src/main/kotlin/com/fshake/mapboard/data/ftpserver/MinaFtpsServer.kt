package com.fshake.mapboard.data.ftpserver

import java.net.BindException
import org.apache.mina.util.ExceptionMonitor
import org.apache.ftpserver.FtpServer
import org.apache.ftpserver.FtpServerFactory
import org.apache.ftpserver.command.Command
import org.apache.ftpserver.command.impl.ABOR
import org.apache.ftpserver.command.impl.CDUP
import org.apache.ftpserver.command.impl.CWD
import org.apache.ftpserver.command.impl.DELE
import org.apache.ftpserver.command.impl.DefaultCommandFactory
import org.apache.ftpserver.command.impl.EPSV
import org.apache.ftpserver.command.impl.FEAT
import org.apache.ftpserver.command.impl.LIST
import org.apache.ftpserver.command.impl.MDTM
import org.apache.ftpserver.command.impl.MLSD
import org.apache.ftpserver.command.impl.MLST
import org.apache.ftpserver.command.impl.NLST
import org.apache.ftpserver.command.impl.NOOP
import org.apache.ftpserver.command.impl.OPTS
import org.apache.ftpserver.command.impl.PASV
import org.apache.ftpserver.command.impl.PASS
import org.apache.ftpserver.command.impl.PORT
import org.apache.ftpserver.command.impl.PWD
import org.apache.ftpserver.command.impl.QUIT
import org.apache.ftpserver.command.impl.REST
import org.apache.ftpserver.command.impl.RETR
import org.apache.ftpserver.command.impl.SIZE
import org.apache.ftpserver.command.impl.STOR
import org.apache.ftpserver.command.impl.SYST
import org.apache.ftpserver.command.impl.TYPE
import org.apache.ftpserver.command.impl.USER
import org.apache.ftpserver.filesystem.nativefs.NativeFileSystemFactory
import org.apache.ftpserver.ftplet.DefaultFtpReply
import org.apache.ftpserver.ftplet.FtpReply
import org.apache.ftpserver.ftplet.FtpRequest
import org.apache.ftpserver.ftplet.FtpSession
import org.apache.ftpserver.ftplet.Ftplet
import org.apache.ftpserver.ftplet.FtpletContext
import org.apache.ftpserver.ftplet.FtpletResult
import org.apache.ftpserver.listener.ListenerFactory
import timber.log.Timber

/**
 * MINA FtpServer 的实现。
 *
 * 四处容易被 MINA 默认值坑到的地方，这里都显式写死：
 * 1. **home 目录**：匿名用户的 home 设成 [FtpServerConfig.rootDir] 的绝对路径，并且
 *    `NativeFileSystemFactory.setCreateHome(false)`。不创建是怕上层给的路径写错时
 *    在设备上凭空造出目录树；home 一旦退化成进程当前目录，MINA 的越界检查就形同虚设。
 * 2. **监听地址**：显式 `0.0.0.0`，不用“留空=通配”的默认行为——留空时绑哪个地址族取决于
 *    系统的双栈配置，部分设备上会只监听 IPv6，IPv4 的桌面端连不上。
 * 3. **命令白名单**：用 [FtpServerConfig.ALLOWED_COMMANDS]，通过 `DefaultCommandFactory`
 *    只注册这些命令；MINA 对未注册命令回 502，不需要自己写拒绝逻辑。
 * 4. **父目录路径**：MINA 对根下的 `..` 是“钳制”而不是报错（`CWD ..` 回 250 但停在 `/`，
 *    `STOR ../x` 落成根里的 `x`），见 [ParentPathGuard]——我们显式回 550，让越界是硬失败，
 *    而不是依赖某个版本的钳制行为。
 *
 * 线程安全：`start`/`stop` 共用一把锁，因为前台服务的 `onStartCommand` 与界面按钮可能
 * 同时调用；`isRunning` 用 volatile 暴露，读的地方不需要抢锁。
 */
class MinaFtpsServer(private val config: FtpServerConfig) : FtpsServer {

    private val lock = Any()

    /**
     * 当前实例。每次 `start()` 都重建，因为 MINA 的 `DefaultFtpServer` 一旦 `stop()`
     * 就会清掉内部上下文，再 `start()` 直接抛 “FtpServer has been stopped. Restart is
     * not supported”，而“被系统杀掉后重新拉起”是前台服务的常态。
     */
    private var server: FtpServer? = null

    @Volatile
    private var running = false

    override val isRunning: Boolean
        get() = running

    override fun start() {
        synchronized(lock) {
            if (running) {
                return
            }
            // 构造期的失败（命令表配错、系统给不出监听器）和绑定失败一样属于“启动失败”，
            // 上层只关心一个异常类型与一个 portInUse 标记
            val fresh = try {
                buildServer()
            } catch (e: Exception) {
                throw startFailure(e)
            }
            try {
                fresh.start()
            } catch (e: Exception) {
                releaseAfterFailedStart(fresh)
                throw startFailure(e)
            }
            server = fresh
            running = true
        }
    }

    override fun stop() {
        synchronized(lock) {
            val current = server ?: return
            // 先落状态再停：MINA 的 stop 抛异常时也不能让界面一直显示“运行中”
            server = null
            running = false
            try {
                current.stop()
            } catch (e: Exception) {
                // 监听器已经解绑，剩下的是进程内对象；这里再抛只会让前台服务的 onDestroy 崩掉
                Timber.w(e, "停止 FTP 服务端时报错")
            }
        }
    }

    private fun buildServer(): FtpServer {
        // MINA 自己的异常默认走 slf4j（我们只有空绑定，等于丢了），accept 线程出的错会表现成
        // “端口在听、连上去没响应”这种极难排查的样子。统一转进 Timber，设备日志里才看得见。
        ExceptionMonitor.setInstance(
            object : ExceptionMonitor() {
                override fun exceptionCaught(cause: Throwable) {
                    Timber.w(cause, "MINA 内部异常")
                }
            },
        )
        val factory = FtpServerFactory()
        factory.setUserManager(AnonymousUserManager(config.rootDir.absolutePath))
        factory.setFileSystem(
            NativeFileSystemFactory().apply { setCreateHome(false) },
        )
        factory.setCommandFactory(DefaultCommandFactory(commandMap()))
        factory.setFtplets(ftplets())

        val listenerFactory = ListenerFactory()
        listenerFactory.setPort(config.port)
        listenerFactory.setServerAddress(SERVER_ADDRESS)
        // 这里管的是“连上但还没登录”的连接；登录后的空闲由匿名用户的 maxIdleTime 管
        listenerFactory.setIdleTimeout(LISTENER_IDLE_TIMEOUT_SECONDS)

        factory.addListener(DEFAULT_LISTENER_NAME, listenerFactory.createListener())
        return factory.createServer()
    }

    /**
     * 命令表。键必须是 [FtpServerConfig.ALLOWED_COMMANDS] 里的名字，`DefaultCommandFactory`
     * 会自己把请求转成大写再查表。
     */
    private fun commandMap(): Map<String, Command> {
        val commands: Map<String, Command> = buildMap<String, Command> {
            put("USER", USER())
            put("PASS", PASS())
            put("QUIT", QUIT())
            put("NOOP", NOOP())
            put("FEAT", FEAT())
            put("OPTS", OPTS())
            put("SYST", SYST())
            put("TYPE", TYPE())
            put("PWD", PWD())
            put("CWD", CWD())
            put("CDUP", CDUP())
            put("SIZE", SIZE())
            put("MDTM", MDTM())
            put("REST", REST())
            put("EPSV", EPSV())
            put("PASV", PASV())
            put("PORT", PORT())
            put("LIST", LIST())
            put("NLST", NLST())
            put("MLSD", MLSD())
            put("MLST", MLST())
            put("STOR", STOR())
            // 下载：日志、轨迹、地图数据这几类对外目录都要能把文件取回电脑
            put("RETR", RETR())
            put("DELE", DELE())
            put("ABOR", ABOR())
        }
        // 白名单是对外的契约，注册表是实际生效的东西；两者漂移会表现为某个命令“突然 502”，
        // 很难查，所以在装配时直接炸掉
        check(commands.keys == FtpServerConfig.ALLOWED_COMMANDS) {
            "命令表与 ALLOWED_COMMANDS 不一致：" +
                "多了 ${commands.keys - FtpServerConfig.ALLOWED_COMMANDS}，" +
                "少了 ${FtpServerConfig.ALLOWED_COMMANDS - commands.keys}"
        }
        return commands
    }

    /** 只装一个 Ftplet：拦路径里的 “..”，理由见 [ParentPathGuard]。 */
    private fun ftplets(): Map<String, Ftplet> =
        mapOf<String, Ftplet>(PARENT_PATH_GUARD_NAME to ParentPathGuard())

    private fun startFailure(error: Throwable): FtpServerStartException =
        FtpServerStartException(
            portInUse = isPortInUse(error),
            message = error.message ?: error.toString(),
            cause = error,
        )

    /**
     * MINA 的绑定失败不是原样抛 `BindException`：`NioListener` 会包成
     * `FtpServerConfigurationException`，MINA 自己还可能再包一层 `RuntimeIoException`，
     * 所以只能顺着 cause 链找。判定成 `portInUse` 的后果是上层提示“端口 2222 被占用”，
     * 比“启动失败”有用得多。
     */
    private fun isPortInUse(error: Throwable): Boolean {
        var current: Throwable? = error
        var depth = 0
        while (current != null && depth < MAX_CAUSE_DEPTH) {
            if (current is BindException) {
                return true
            }
            current = current.cause
            depth++
        }
        return false
    }

    private fun releaseAfterFailedStart(failed: FtpServer) {
        try {
            failed.stop()
        } catch (e: Exception) {
            // 启动已经失败，收尾再抛只会盖住真正的失败原因（端口占用可能就藏在这里）
            Timber.w(e, "FTP 启动失败后的清理也失败")
        }
    }

    private companion object {
        /** `FtpServerFactory` 默认监听器的名字，换名字上层就找不到它。 */
        const val DEFAULT_LISTENER_NAME = "default"

        /** 监听整个 IPv4 地址族，桌面端从局域网连进来。 */
        const val SERVER_ADDRESS = "0.0.0.0"

        /** 未登录连接的空闲上限（秒），与 MINA 默认值一致，写出来是为了不让它随版本变。 */
        const val LISTENER_IDLE_TIMEOUT_SECONDS = 300

        /** 异常链深度上限，防止个别库构造出环状 cause。 */
        const val MAX_CAUSE_DEPTH = 32

        /** Ftplet 的注册名，只用于服务端内部查找。 */
        const val PARENT_PATH_GUARD_NAME = "parentPathGuard"
    }
}

/**
 * 拒绝参数里带 “..” 路径段的命令。
 *
 * 为什么不只靠 MINA：实测 1.2.1 的 `NativeFileSystemView` 对根目录下的 “..” 是钳制而不是
 * 报错——`CWD ..` 回 250 但停在 `/`，`STOR ../x` 会落成根目录里的 `x`。越界确实没有发生，
 * 但客户端会以为路径生效了，而且“钳制”是 MINA 的实现细节，换个版本就可能变成别的行为。
 * 这里显式回 550，让收件箱的边界是硬失败。
 *
 * 只拦带路径参数的命令：USER/PASS 的参数是用户名与口令，不能因为口令里恰好有斜杠就拒绝。
 * RETR 也在其中——它会把文件内容发给客户端，比“写错位置”更需要硬失败。
 */
private class ParentPathGuard : Ftplet {

    override fun init(context: FtpletContext) {}

    override fun destroy() {}

    override fun onConnect(session: FtpSession): FtpletResult {
        Timber.d("FTP 会话建立：%s", session.sessionId)
        return FtpletResult.DEFAULT
    }

    override fun onDisconnect(session: FtpSession): FtpletResult = FtpletResult.DEFAULT

    override fun afterCommand(
        session: FtpSession,
        request: FtpRequest,
        reply: FtpReply,
    ): FtpletResult = FtpletResult.DEFAULT

    override fun beforeCommand(session: FtpSession, request: FtpRequest): FtpletResult {
        val argument = request.argument
        if (argument == null || request.command.uppercase() !in PATH_COMMANDS) {
            return FtpletResult.DEFAULT
        }
        // 按路径段比，不能直接 contains("..")：正常文件名里可以有 “..”（如 a..b.mbmpkg）
        if (argument.split('/', '\\').none { it == ".." }) {
            return FtpletResult.DEFAULT
        }
        session.write(
            DefaultFtpReply(FtpReply.REPLY_550_REQUESTED_ACTION_NOT_TAKEN, "路径不能包含 ..：$argument"),
        )
        return FtpletResult.SKIP
    }
}

/** 接受路径参数的命令；其余命令的参数不参与路径解析，不在拦截范围内。 */
private val PATH_COMMANDS: Set<String> = setOf(
    "CWD", "CDUP", "STOR", "RETR", "DELE", "SIZE", "MDTM", "MLST", "MLSD", "LIST", "NLST",
)

