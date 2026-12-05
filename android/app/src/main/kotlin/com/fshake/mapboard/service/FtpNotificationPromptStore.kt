package com.fshake.mapboard.service

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * “通知权限有没有问过”的持久化标记。
 *
 * 系统只在第一次请求时弹框；被拒之后再点“打开FTP”，我们这边若不记住“问过”，
 * 就会每次先走一遍权限检查（表现为按钮明显慢半拍，而且在部分机型的“不再询问”
 * 状态下还会闪一下系统界面）。这里只记一个布尔：问过就是问过，不再自动请求。
 */
interface FtpNotificationPromptStore {

    /** 需要请求通知权限且还没问过。 */
    fun shouldAsk(): Boolean

    /** 是否已经问过（允许或拒绝都算）。 */
    fun hasAsked(): Boolean

    /** 记下“已经问过”；允许与拒绝都要记。 */
    fun markAsked()
}

@Singleton
class AndroidFtpNotificationPromptStore @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : FtpNotificationPromptStore {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun shouldAsk(): Boolean = NotificationPermission.needed(context) && !wasAsked()

    override fun hasAsked(): Boolean = wasAsked()

    override fun markAsked() {
        // 用 KTX 的 edit{}：它保证 apply 一定被调用（lint 盯着这一条）
        prefs.edit { putBoolean(KEY_ASKED, true) }
    }

    private fun wasAsked(): Boolean = prefs.getBoolean(KEY_ASKED, false)

    private companion object {
        const val PREFS_NAME = "ftp_notification"
        const val KEY_ASKED = "asked"
    }
}
