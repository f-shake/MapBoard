package com.fshake.mapboard.data.ftpserver

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.ServerSocket
import java.time.Duration
import kotlin.random.Random
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/**
 * 用 `commons-net` 的 [FTPClient] 打真实的服务端。
 *
 * 为什么不用 mock：这一层的价值几乎全在“MINA 的默认行为对不对”上——home 是否真的 chroot、
 * 白名单是否真的回 502、EPSV 能不能传、重启后端口能不能再绑。把 MINA 换成假的就什么都没测到。
 *
 * 时序：客户端 API 本身会等服务器响应，所以这里不用 sleep 猜同步点。
 */
class MinaFtpsServerTest {

    @TempDir
    lateinit var temp: File

    private lateinit var rootDir: File
    private lateinit var config: FtpServerConfig
    private lateinit var server: MinaFtpsServer

    @BeforeEach
    fun setUp() {
        rootDir = File(temp, "inbox").apply { mkdirs() }
        // 端口不能写死 2222：与设备上的真实服务、并行跑的测试都会撞
        config = FtpServerConfig(rootDir = rootDir, port = freePort())
        server = MinaFtpsServer(config)
    }

    /**
     * 兜底：用例在 `server.stop()` 之前就失败时，MINA 的工作线程还活着会把测试 JVM 挂在退出阶段。
     * 用例自己的 finally 已经停过一次，[MinaFtpsServer.stop] 是幂等的，这里再调不会有副作用。
     */
    @AfterEach
    fun tearDown() {
        server.stop()
    }

    @Test
    fun anonymousLoginSucceeds() {
        server.start()
        try {
            for (username in listOf("anonymous", "ftp", "ANONYMOUS")) {
                val client = FTPClient()
                client.setControlEncoding("UTF-8")
                try {
                    client.connect("127.0.0.1", config.port)
                    assertTrue(
                        client.login(username, "任意密码"),
                        "$username 应能登录：${client.getReplyString()}",
                    )
                    assertEquals(230, client.getReplyCode(), "登录成功应回 230")
                } finally {
                    disconnectQuietly(client)
                }
            }
        } finally {
            server.stop()
        }
        assertFalse(server.isRunning, "stop() 之后不应再是运行状态")
    }

    @Test
    fun uploadStoresExactBytes() {
        val payload = randomBytes(1 shl 20)
        server.start()
        val client = connect()
        try {
            assertTrue(
                client.storeFile("payload.bin", ByteArrayInputStream(payload)),
                "1 MB 上传应成功：${client.getReplyString()}",
            )
        } finally {
            disconnectQuietly(client)
            server.stop()
        }

        val stored = File(rootDir, "payload.bin")
        assertEquals(payload.size.toLong(), stored.length(), "落盘大小应与上传一致")
        assertTrue(stored.readBytes().contentEquals(payload), "落盘内容应与上传的随机字节逐字节一致")
    }

    /**
     * 下载（RETR）：目录里已有的文件（日志目录就是这种场景）与刚上传的文件都要取回，字节一致。
     *
     * 2026-12-07 用户从小米14 的日志目录拉 mapboard.log 被 502 挡住，原因是白名单漏了 RETR；
     * 界面文案写的是“只能读写下面选中的目录”，对外目录又有日志/轨迹/数据三档，不能下载等于
     * 那三档只剩上传和删除。这条用例把“能取回、内容一致”钉住。
     */
    @Test
    fun downloadReturnsExactBytes() {
        val existing = randomBytes(64 * 1024, seed = 3)
        File(rootDir, "mapboard.log").writeBytes(existing)
        val uploaded = randomBytes(4096, seed = 4)
        server.start()
        val client = connect()
        try {
            assertTrue(
                client.storeFile("取回测试.bin", ByteArrayInputStream(uploaded)),
                "上传失败：${client.getReplyString()}",
            )
            for ((name, expected) in listOf("mapboard.log" to existing, "取回测试.bin" to uploaded)) {
                val downloaded = ByteArrayOutputStream()
                assertTrue(
                    client.retrieveFile(name, downloaded),
                    "$name 应能下载：${client.getReplyString()}",
                )
                assertTrue(
                    downloaded.toByteArray().contentEquals(expected),
                    "$name 下载内容应与磁盘字节一致",
                )
            }
        } finally {
            disconnectQuietly(client)
            server.stop()
        }
    }

    @Test
    fun uploadingSameNameOverwrites() {
        val first = randomBytes(1 shl 20, seed = 1)
        val second = randomBytes(1 shl 20, seed = 2)
        server.start()
        val client = connect()
        try {
            assertTrue(client.storeFile("overwrite.bin", ByteArrayInputStream(first)))
            assertTrue(client.storeFile("overwrite.bin", ByteArrayInputStream(second)))
        } finally {
            disconnectQuietly(client)
            server.stop()
        }

        val files = rootDir.listFiles().orEmpty().filter { it.isFile }
        assertEquals(1, files.size, "同名再传不应产生第二个文件：${files.map { it.name }}")
        val stored = File(rootDir, "overwrite.bin")
        assertEquals(second.size.toLong(), stored.length(), "大小应等于第二次上传")
        assertTrue(stored.readBytes().contentEquals(second), "内容应换成第二次上传的字节")
    }

    @Test
    fun deleteRemovesFile() {
        server.start()
        val client = connect()
        try {
            assertTrue(client.storeFile("delete-me.bin", ByteArrayInputStream(randomBytes(1024))))
            assertTrue(client.deleteFile("delete-me.bin"), "DELE 应成功：${client.getReplyString()}")
            assertEquals(250, client.getReplyCode(), "DELE 成功应回 250")
        } finally {
            disconnectQuietly(client)
            server.stop()
        }
        assertFalse(File(rootDir, "delete-me.bin").exists(), "文件应已从服务器目录删除")
    }

    @Test
    fun sizeReportsByteCount() {
        val payload = randomBytes(64 * 1024)
        server.start()
        val client = connect()
        try {
            assertTrue(client.storeFile("size.bin", ByteArrayInputStream(payload)))
            assertEquals(payload.size.toString(), client.getSize("size.bin"), "SIZE 应返回字节数")
            assertEquals(213, client.getReplyCode(), "SIZE 成功应回 213")
        } finally {
            disconnectQuietly(client)
            server.stop()
        }
    }

    @Test
    fun chineseFileNameRoundTrips() {
        val name = "宁波影像.mbmpkg"
        val payload = randomBytes(4096)
        server.start()
        val client = connect()
        try {
            assertTrue(
                client.storeFile(name, ByteArrayInputStream(payload)),
                "中文文件名应能上传：${client.getReplyString()}",
            )
            val listed = client.listFiles().map { it.name }
            assertTrue(listed.contains(name), "LIST 应原样列出中文文件名，实际 $listed")
        } finally {
            disconnectQuietly(client)
            server.stop()
        }

        val stored = File(rootDir, name)
        assertTrue(stored.isFile, "服务器目录里应出现中文文件名")
        assertTrue(stored.readBytes().contentEquals(payload), "中文名文件的内容也应一致")
    }

    @Test
    fun commandsOutsideWhitelistAreRejected() {
        server.start()
        val client = connect()
        try {
            assertTrue(client.storeFile("keep.bin", ByteArrayInputStream(randomBytes(1024))))
            val before = snapshot()

            val replies = mapOf(
                "MKD" to client.sendCommand("MKD", "新目录"),
                "RMD" to client.sendCommand("RMD", "旧目录"),
                "RNFR" to client.sendCommand("RNFR", "keep.bin"),
                "APPE" to client.sendCommand("APPE", "keep.bin"),
                "SITE" to client.sendCommand("SITE", "CHMOD 777 keep.bin"),
            )
            replies.forEach { (command, code) ->
                assertTrue(code == 500 || code == 502, "$command 应被拒绝（500/502），实际 $code")
            }
            assertEquals(before, snapshot(), "被拒绝的命令不应改动文件系统")
            assertFalse(File(rootDir, "新目录").exists(), "MKD 被拒绝后不应真的建目录")
        } finally {
            disconnectQuietly(client)
            server.stop()
        }
    }

    @Test
    fun pathsCannotEscapeRoot() {
        val escapeName = "逃逸.txt"
        server.start()
        val client = connect()
        try {
            assertFalse(
                client.changeWorkingDirectory(".."),
                "CWD .. 应被拒绝：${client.getReplyString()}",
            )
            assertEquals("/", client.printWorkingDirectory(), "被拒绝后工作目录仍应是虚拟根")

            assertFalse(
                client.storeFile("../$escapeName", ByteArrayInputStream(randomBytes(16))),
                "STOR ../ 应被拒绝：${client.getReplyString()}",
            )
            assertFalse(
                client.storeFile("/../../$escapeName", ByteArrayInputStream(randomBytes(16))),
                "STOR /../../ 应被拒绝：${client.getReplyString()}",
            )
            // 读路径也要硬失败：RETR 会把文件内容发出去，不能只靠 MINA 的钳制行为
            assertEquals(
                550,
                client.sendCommand("RETR", "../$escapeName"),
                "RETR ../ 应被拒绝：${client.getReplyString()}",
            )
        } finally {
            disconnectQuietly(client)
            server.stop()
        }

        assertFalse(File(rootDir.parentFile, escapeName).exists(), "rootDir 的父目录里不该出现逃逸文件")
        assertFalse(File(temp, escapeName).exists(), "临时目录里不该出现逃逸文件")
        assertFalse(File(rootDir, escapeName).exists(), "也不该被钳制成根目录里的同名文件")
    }

    @Test
    fun listingShowsUploadedFile() {
        server.start()
        val client = connect()
        try {
            assertTrue(client.storeFile("listing.bin", ByteArrayInputStream(randomBytes(256))))
            val listed = client.listFiles().map { it.name }
            assertTrue(listed.contains("listing.bin"), "LIST 应列出刚上传的文件，实际 $listed")
            val machineReadable = client.mlistDir().map { it.name }
            assertTrue(
                machineReadable.contains("listing.bin"),
                "MLSD 应列出刚上传的文件，实际 $machineReadable",
            )
        } finally {
            disconnectQuietly(client)
            server.stop()
        }
    }

    /**
     * FluentFTP（桌面端用的客户端）建立连接后大致就这么走：先问能力、切 UTF-8、读系统类型与
     * 工作目录、切二进制、对已存在的文件问大小，再用 EPSV 传。
     */
    @Test
    fun fluentFtpCommandSequenceIsAccepted() {
        // 先直接放一个文件，让 SIZE 这一步对应“客户端发现同名文件已存在”
        File(rootDir, "existing.bin").writeBytes(randomBytes(123, seed = 3))
        val payload = randomBytes(2048, seed = 4)

        server.start()
        val client = FTPClient()
        client.setControlEncoding("UTF-8")
        client.setUseEPSVwithIPv4(true)
        try {
            client.connect("127.0.0.1", config.port)
            assertTrue(client.login("anonymous", "anonymous@example.com"), "匿名登录应成功")
            client.enterLocalPassiveMode()

            val replies = linkedMapOf<String, Int>()
            replies["FEAT"] = client.sendCommand("FEAT")
            replies["OPTS UTF8 ON"] = client.sendCommand("OPTS", "UTF8 ON")
            replies["SYST"] = client.sendCommand("SYST")
            replies["PWD"] = client.sendCommand("PWD")
            // 走 setFileType 而不是裸 sendCommand：它发的就是 TYPE I，同时把客户端自己的
            // fileType 也切成二进制；否则 commons-net 仍按 ASCII 在本地把 LF 换成 CRLF，
            // 传上去的字节会多出来
            assertTrue(
                client.setFileType(FTP.BINARY_FILE_TYPE),
                "TYPE I 失败：${client.getReplyString()}",
            )
            replies["TYPE I"] = client.getReplyCode()
            replies["SIZE"] = client.sendCommand("SIZE", "existing.bin")
            replies["EPSV"] = client.sendCommand("EPSV")

            assertTrue(
                client.storeFile("fluent.bin", ByteArrayInputStream(payload)),
                "EPSV 下的 STOR 应成功：${client.getReplyString()}",
            )
            replies["STOR"] = client.getReplyCode()
            replies["QUIT"] = client.sendCommand("QUIT")

            replies.forEach { (step, code) ->
                assertTrue(code in 200..399, "$step 的返回码 $code 不在 2xx/3xx")
            }
        } finally {
            disconnectQuietly(client)
            server.stop()
        }
        val stored = File(rootDir, "fluent.bin")
        assertEquals(payload.size.toLong(), stored.length(), "EPSV 上传应真的落盘")
        assertTrue(stored.readBytes().contentEquals(payload), "EPSV 上传的内容应逐字节一致")
    }

    @Test
    fun stopThenStartListensAgain() {
        server.start()
        assertTrue(server.isRunning, "start() 后应在运行")

        server.stop()
        assertFalse(server.isRunning, "stop() 后不应在运行")
        server.stop() // 幂等：再停一次不应抛
        assertFalse(server.isRunning)

        server.start()
        assertTrue(server.isRunning, "重启后应重新在运行")
        val client = connect()
        try {
            assertTrue(
                client.storeFile("after-restart.bin", ByteArrayInputStream(randomBytes(128))),
                "重启后应能再次监听并接收文件：${client.getReplyString()}",
            )
        } finally {
            disconnectQuietly(client)
            server.stop()
        }
        assertTrue(File(rootDir, "after-restart.bin").isFile, "重启后的上传应落盘")
    }

    @Test
    fun busyPortIsReportedAsPortInUse() {
        ServerSocket(config.port).use {
            val blocked = MinaFtpsServer(config)
            try {
                val error = assertThrows(FtpServerStartException::class.java) { blocked.start() }
                assertTrue(
                    error.portInUse,
                    "端口被占用时 portInUse 应为 true，实际 message=${error.message}",
                )
                assertFalse(blocked.isRunning, "启动失败后不应是运行状态")
            } finally {
                blocked.stop()
            }
        }
    }

    private fun connect(): FTPClient {
        val client = FTPClient()
        client.setControlEncoding("UTF-8")
        // 给数据连接一个上限：服务端行为不对时应当快速失败，而不是把测试挂死
        client.setDataTimeout(Duration.ofSeconds(30))
        try {
            client.connect("127.0.0.1", config.port)
            assertTrue(client.login(ANONYMOUS, "任意密码"), "匿名登录失败：${client.getReplyString()}")
            assertTrue(
                client.setFileType(FTP.BINARY_FILE_TYPE),
                "TYPE I 失败：${client.getReplyString()}",
            )
            client.enterLocalPassiveMode()
            return client
        } catch (e: Throwable) {
            disconnectQuietly(client)
            throw e
        }
    }

    private fun disconnectQuietly(client: FTPClient) {
        runCatching {
            if (client.isConnected) {
                client.disconnect()
            }
        }
    }

    /** 文件系统快照：相对路径到字节数，用来断言“被拒绝的命令没有产生任何副作用”。 */
    private fun snapshot(): Map<String, Long> =
        rootDir.walk()
            .filter { it.isFile }
            .associate { it.relativeTo(rootDir).invariantSeparatorsPath to it.length() }

    private fun randomBytes(size: Int, seed: Int = 20_261_205): ByteArray = Random(seed).nextBytes(size)

    private fun freePort(): Int = ServerSocket(0).use { it.localPort }

    private companion object {
        const val ANONYMOUS: String = "anonymous"
    }
}
