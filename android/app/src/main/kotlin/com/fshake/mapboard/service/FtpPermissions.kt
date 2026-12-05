package com.fshake.mapboard.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * 通知权限的最小判断。
 *
 * FTP 服务有没有通知都能跑：权限被拒时只是通知栏里不会出现停止按钮，用户仍可回应用里停。
 * 所以这里只回答“要不要请求”和“给没给”，不负责发起请求（请求由界面在开启 FTP 前发起）。
 */
object FtpPermissions {

    /** 需要请求通知权限吗：Android 13 起才有这个运行时权限，低版本装好即有。 */
    fun needsNotificationPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission(context)

    /** 现在有通知权限吗；低版本恒为 true。 */
    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        }
        return true
    }
}
