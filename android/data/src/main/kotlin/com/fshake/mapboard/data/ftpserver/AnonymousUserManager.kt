package com.fshake.mapboard.data.ftpserver

import org.apache.ftpserver.ftplet.Authentication
import org.apache.ftpserver.ftplet.AuthenticationFailedException
import org.apache.ftpserver.ftplet.Authority
import org.apache.ftpserver.ftplet.FtpException
import org.apache.ftpserver.ftplet.User
import org.apache.ftpserver.ftplet.UserManager
import org.apache.ftpserver.usermanager.AnonymousAuthentication
import org.apache.ftpserver.usermanager.UsernamePasswordAuthentication
import org.apache.ftpserver.usermanager.impl.BaseUser
import org.apache.ftpserver.usermanager.impl.ConcurrentLoginPermission
import org.apache.ftpserver.usermanager.impl.WritePermission

/**
 * 只认 anonymous / ftp 的用户管理。
 *
 * 为什么不用 `PropertiesUserManager`：那个实现要一个 users.properties 文件（路径还得能在
 * Android 上写），而这里只有一个固定账号——多一个配置文件就多一处部署时可能缺的东西。
 *
 * [homeDirectory] 必须是 [FtpServerConfig.rootDir] 的绝对路径：MINA 用 home 目录当虚拟根，
 * 用户看到的 `/` 就是它，越界检查也是拿这个字符串做前缀比较。设成 `.` 或空串会退化成
 * 进程当前目录，等于没有 chroot。
 */
class AnonymousUserManager(private val homeDirectory: String) : UserManager {

    override fun getUserByName(username: String): User? =
        if (isAnonymous(username)) {
            newUser()
        } else {
            null
        }

    override fun getAllUserNames(): Array<String> = ACCEPTED_NAMES.toTypedArray()

    override fun delete(username: String) {
        throw FtpException("匿名账号不可删除：$username")
    }

    override fun save(user: User) {
        throw FtpException("匿名账号不可修改：${user.name}")
    }

    override fun doesExist(username: String): Boolean = isAnonymous(username)

    override fun authenticate(authentication: Authentication): User {
        val username = when (authentication) {
            // 匿名登录时 MINA 走的是 AnonymousAuthentication，口令为空；这里不校验口令
            is AnonymousAuthentication -> UserManager.ANONYMOUS
            is UsernamePasswordAuthentication -> authentication.getUsername()
            else -> throw AuthenticationFailedException(
                "不支持的身份验证方式：${authentication.javaClass.name}",
            )
        }
        if (!isAnonymous(username)) {
            throw AuthenticationFailedException("只允许匿名登录，收到用户名：$username")
        }
        return newUser()
    }

    override fun getAdminName(): String = UserManager.ANONYMOUS

    override fun isAdmin(username: String): Boolean = false

    /**
     * 每次登录都新建一份 [BaseUser]：MINA 会把用户对象挂在会话上，会话之间不该共享
     * 同一份可变状态（`BaseUser` 的字段全是 setter）。
     */
    private fun newUser(): BaseUser = BaseUser().apply {
        setName(UserManager.ANONYMOUS)
        setEnabled(true)
        // 必须带外层限定：apply 的接收者 BaseUser 自己也有 homeDirectory 属性，
        // 不限定的话读到的是接收者的 null，MINA 随后会因为“home 为空”拒绝一切路径
        setHomeDirectory(this@AnonymousUserManager.homeDirectory)
        setAuthorities(AUTHORITIES)
        setMaxIdleTime(IDLE_TIMEOUT_SECONDS)
    }

    /** 大小写不敏感：客户端可能发 `anonymous`、`Anonymous` 或 `ANONYMOUS`，都当同一个账号。 */
    private fun isAnonymous(username: String?): Boolean =
        username != null && ACCEPTED_NAMES.any { it.equals(username, ignoreCase = true) }

    private companion object {
        /** 空闲 60 秒断开：手机被切走、桌面端崩溃都会留下半死的控制连接，不回收会占着端口。 */
        const val IDLE_TIMEOUT_SECONDS = 60

        /**
         * 每次登录现造一份权限表。`WritePermission` 允许上传与删除，`ConcurrentLoginPermission(0, 0)`
         * 表示不限并发登录数（同一台电脑的 FluentFTP 可能开多个连接，限死会莫名其妙登录失败）；
         * 这些对象本身无状态，共享也行，但一行 `listOf` 换掉共享可变列表的风险很划算。
         */
        val AUTHORITIES: List<Authority> = listOf(WritePermission(), ConcurrentLoginPermission(0, 0))

        /** `ftp` 是 FTP 客户端的传统匿名别名，和 `anonymous` 等价。 */
        val ACCEPTED_NAMES: List<String> = listOf(UserManager.ANONYMOUS, "ftp")
    }
}
