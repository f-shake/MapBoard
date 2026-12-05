package com.fshake.mapboard.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.fshake.mapboard.MainActivity
import com.fshake.mapboard.R
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * FTP 前台服务的常驻通知。
 *
 * 通知是用户唯一能在应用退到后台后停掉 FTP 的入口，所以它常驻、不响铃、不弹横幅；
 * 地址就绪后由服务用新文案再走一次 startForeground 更新同一份通知。
 *
 * 用 [NotificationCompat] 而不是平台 Builder：平台的 `setSilent` 并不存在
 * （那是 compat 的方法），而 compat 的 `setForegroundServiceBehavior` 在所有版本都能安全调。
 */
@Singleton
class FtpNotifications @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {

    /** 建通知渠道；已存在就什么都不做，渠道的重要性与名字建好后归用户掌控。 */
    fun ensureChannel() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) {
            return
        }
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.ftp_notification_channel),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    /** 运行中的常驻通知。[addressText] 为空时用 [R.string.ftp_notification_no_address]。 */
    fun running(addressText: String): Notification {
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle(context.getString(R.string.ftp_notification_title))
            .setContentText(
                if (addressText.isBlank()) {
                    context.getString(R.string.ftp_notification_no_address)
                } else {
                    context.getString(R.string.ftp_notification_text, addressText)
                },
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(contentIntent())
            .addAction(0, context.getString(R.string.ftp_notification_action_stop), stopIntent())

        // FOREGROUND_SERVICE_IMMEDIATE 只在 API 31+ 存在；低版本没有这个行为位，跳过即可
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        }
        return builder.build()
    }

    /** 通知栏“停止”：发一个 ACTION_STOP 给已运行的服务，由它自己 stopSelf 收尾。 */
    fun stopIntent(): PendingIntent = PendingIntent.getService(
        context,
        REQUEST_CODE_STOP,
        Intent(context, FtpForegroundService::class.java).setAction(FtpForegroundService.ACTION_STOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** 点通知回到应用；SINGLE_TOP 避免在已有任务栈上再叠一个 Activity。 */
    private fun contentIntent(): PendingIntent = PendingIntent.getActivity(
        context,
        REQUEST_CODE_OPEN,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        const val NOTIFICATION_ID = 2222
        const val CHANNEL_ID = "file_channel"

        // 两个 PendingIntent 类型不同，请求码即使相同也不会互相覆盖；分开写只为读代码时更明确
        private const val REQUEST_CODE_STOP = 1
        private const val REQUEST_CODE_OPEN = 0
    }
}
