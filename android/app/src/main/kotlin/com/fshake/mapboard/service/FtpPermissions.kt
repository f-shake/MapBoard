package com.fshake.mapboard.service

import android.content.Context

/**
 * FTP 侧的通知权限判断。
 *
 * FTP 服务有没有通知都能跑：权限被拒时只是通知栏里不会出现停止按钮，用户仍可回应用里停。
 * 真正的判断在 [NotificationPermission]，这里只是保留 FTP 侧原有的名字，避免两处各写一份
 * 同一个系统权限的检查（两份真相迟早只改到一份）。
 */
object FtpPermissions {

    /** 需要请求通知权限吗。 */
    fun needsNotificationPermission(context: Context): Boolean = NotificationPermission.needed(context)

    /** 现在有通知权限吗；低版本恒为 true。 */
    fun hasNotificationPermission(context: Context): Boolean = NotificationPermission.granted(context)
}
