package com.fshake.mapboard.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * 通知权限的唯一判断点。
 *
 * 为什么单独抽出来：FTP 与轨迹两个前台服务都要在 Android 13+ 申请同一个
 * `POST_NOTIFICATIONS`，早先 `FtpPermissions` 与 `TrackPermissions` 各写了一份相同的判断。
 * 两份真相的危险不在今天，而在有人只改其中一份——那会变成“FTP 认为没权限、轨迹认为有权限”，
 * 界面上一个申请、一个不申请，谁都看不出问题在哪。
 *
 * 语义：权限被拒不等于功能不可用。FTP 只是少一个通知栏停止按钮；轨迹照常记录，只是看不到
 * 常驻通知（§7 E9），所以这里只回答“要不要请求 / 给没给”，不负责发起请求。
 */
object NotificationPermission {

    /** 需要请求通知权限吗：Android 13 起才有这个运行时权限，低版本装好即有。 */
    fun needed(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !granted(context)

    /** 现在有通知权限吗；低版本恒为 true。 */
    fun granted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        }
        return true
    }
}
