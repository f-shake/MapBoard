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
import com.fshake.mapboard.domain.model.SpeedUnit
import com.fshake.mapboard.domain.model.TrackStats
import com.fshake.mapboard.ui.notificationDurationText
import com.fshake.mapboard.ui.resolve
import com.fshake.mapboard.ui.trackDistanceText
import com.fshake.mapboard.ui.trackSpeedText
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 轨迹记录的常驻通知。
 *
 * 通知同时是“记录确实在跑”的凭证和“停止”的入口：应用退到后台后，用户唯一能停掉记录
 * 又不回到应用的方式就是它。所以它常驻、不响铃、不弹横幅，正文按“通知更新间隔”
 * （默认 60 秒）由服务重建成最新的用时 · 里程 · 当前速度。
 *
 * 不单独做一个“已停止”的通知：停止后记录状态由界面上的浮条与列表表达，多留一条通知
 * 反而要求用户手动清掉。
 */
@Singleton
class TrackNotifications @Inject constructor(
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
            context.getString(R.string.track_notification_channel),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    /**
     * 记录中的常驻通知。
     *
     * [stats] 为 null（刚启动、还没算出第一份统计）时按空统计显示，用户可以立刻看到
     * “0分 · 0 m · —”而不是一条没有正文的通知（空统计没有当前速度，走“未知”单位文案）。
     *
     * [elapsedMillis] 由服务按墙钟算好传进来，不在这里读 `stats.durationMillis`：后者是
     * “最后一颗落库点 − 会话开始”，地铁、隧道里没点可落时它会冻住（用户 2026-12-08 看到
     * 通知停在 4 分钟）。口径与气泡、底栏同一条，见 `recordingDurationMillis`。
     *
     * 用时只显示到分钟：通知最快也要几十秒才重建一次，秒数在两条通知之间不会变。
     *
     * 标题固定为“轨迹记录”，不再把 GPX 文件名塞进 subText（用户 2026-12-07 要求去掉）：
     * 那串 `20261205-143012` 对正在看通知的人没有任何信息量，“轨迹记录 · 文件名”反而
     * 把标题挤长。
     */
    fun running(stats: TrackStats?, elapsedMillis: Long, speedUnit: SpeedUnit): Notification {
        val current = stats ?: TrackStats.Empty
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle(context.getString(R.string.track_notification_title))
            .setContentText(
                context.getString(
                    R.string.track_notification_text,
                    notificationDurationText(elapsedMillis).resolve(context),
                    formatDistance(current.distanceMeters),
                    // 速度与气泡、抽屉同一套格式化与同一个单位设置：三处数字不一致会让用户
                    // 不知道该信哪个
                    trackSpeedText(current.currentSpeedMps, speedUnit).resolve(context),
                ),
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(contentIntent())
            .addAction(0, context.getString(R.string.track_notification_action_stop), stopIntent())

        // FOREGROUND_SERVICE_IMMEDIATE 只在 API 31+ 存在；低版本没有这个行为位，跳过即可
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        }
        return builder.build()
    }

    /**
     * 通知栏“停止”：发一个 ACTION_STOP 给正在跑的服务，由它自己 stopSelf 收尾。
     *
     * 与 [FtpNotifications.stopIntent] 同构：走 `getService`
     * 而不是广播，停止意图不会漏到别的组件，也不需要导出任何接收器。
     */
    fun stopIntent(): PendingIntent = PendingIntent.getService(
        context,
        REQUEST_CODE_STOP,
        Intent(context, TrackForegroundService::class.java)
            .setAction(TrackForegroundService.ACTION_STOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /**
     * 点通知回到应用的地图页。
     *
     * 只拉起 `MainActivity` 是不够的：用户可能正停在设置或属性表上，点“轨迹记录”的通知
     * 却回到那张表，等于没回到现场。带上这个 extra，`MainActivity` 会把它转成一次
     * “回根目的地”的请求（A5 V20①）。
     */
    private fun contentIntent(): PendingIntent = PendingIntent.getActivity(
        context,
        REQUEST_CODE_OPEN,
        Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_OPEN_MAP, true),
        PendingIntent.FLAG_IMMUTABLE,
    )

    /**
     * 里程：单位与阈值统一走 `ui/Formatters.kt`（[trackDistanceText]），只有取字符串这一步
     * 换成 `Context`——通知栏里没有 Compose 的 `stringResource`。
     */
    private fun formatDistance(meters: Double): String =
        trackDistanceText(meters).resolve(context)

    companion object {
        const val NOTIFICATION_ID = 4444
        const val CHANNEL_ID = "track_channel"

        /** 点通知要回到地图页（而不是停在当时的子页面）。 */
        const val EXTRA_OPEN_MAP = "com.fshake.mapboard.extra.OPEN_MAP"

        // 两个 PendingIntent 类型不同，请求码即使相同也不会互相覆盖；分开写只为读代码时更明确
        private const val REQUEST_CODE_STOP = 1
        private const val REQUEST_CODE_OPEN = 0
    }
}
