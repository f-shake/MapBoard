package com.fshake.mapboard.service

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.fshake.mapboard.data.track.TrackServiceLauncher
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import timber.log.Timber

/**
 * 把“拉起/停掉轨迹前台服务”包成 :data 能调的接口。
 *
 * :data 不直接碰 Service 与 Intent；启动被系统拒绝（API 31 起应用在后台时不允许启动
 * 前台服务）只返回 false，由仓储把失败写进状态并显示“轨迹服务启动失败”，这里只留一条
 * 日志方便排查。
 */
@Singleton
class AndroidTrackServiceLauncher @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : TrackServiceLauncher {

    override fun start(): Boolean {
        val intent = Intent(context, TrackForegroundService::class.java)
            .setAction(TrackForegroundService.ACTION_START)
        return runCatching {
            ContextCompat.startForegroundService(context, intent)
            true
        }.getOrElse { e ->
            // 后台启动限制抛的是 ForegroundServiceStartNotAllowedException（IllegalStateException
            // 的子类，API 31 才有）。这里按整个启动失败处理：让界面提示用户回应用里再点。
            Timber.w(e, "无法启动轨迹前台服务")
            false
        }
    }

    override fun stop() {
        // 直接 stopService：它一定会走到服务的 onDestroy，收尾只有一处，不会因为走了
        // 另一条路径（ACTION_STOP）而漏掉“停止记录 + 生成 GPX”。服务没在跑时这就是空操作。
        context.stopService(Intent(context, TrackForegroundService::class.java))
    }
}
