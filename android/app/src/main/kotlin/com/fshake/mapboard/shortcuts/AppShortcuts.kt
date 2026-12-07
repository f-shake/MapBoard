package com.fshake.mapboard.shortcuts

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.fshake.mapboard.MainActivity
import com.fshake.mapboard.R
import com.fshake.mapboard.domain.model.TrackSessionState
import com.fshake.mapboard.domain.repo.TrackRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber

/**
 * 桌面快捷方式（长按图标弹出的那一列）。
 *
 * 为什么用**动态**快捷方式而不是 `res/xml/shortcuts.xml`：debug 构建的 applicationId 带
 * `.debug` 后缀，静态 XML 里的 `targetPackage` 只能写死一个包名，装第二个变体时快捷方式就
 * 指向不存在的应用。动态方式用 `Intent(context, MainActivity::class.java)` 拿运行时包名，
 * 两个变体都是对的。
 *
 * 代价：快捷方式在应用第一次启动之后才出现（系统要求先有动态快捷方式记录）。
 *
 * 三条按状态增删：“开始轨迹”常驻；“停止轨迹”只在记录中（含收尾中）出现；“继续上次”只在
 * 有一条未结束会话时出现。后两条不能常驻——点一条此刻没有意义的快捷方式，比没有这条
 * 快捷方式更糟。
 */
object AppShortcuts {

    /** 快捷方式 id：刷新时按 id 覆盖旧定义。 */
    const val ID_START_TRACK = "start_track"
    const val ID_STOP_TRACK = "stop_track"
    const val ID_RESUME_TRACK = "resume_track"

    /** 串行化刷新：Application 的 session 收集器与 MainActivity.onStart 会并发调进来。 */
    private val refreshMutex = Mutex()

    /**
     * 按当前状态刷新。查一次未结束会话、读一次记录状态，然后交给 [publish]。
     *
     * 由 Application 收集 `repository.session` 触发（开始/停止立刻生效），也由
     * MainActivity.onStart 触发（补一次“未结束会话”的复查——它只随数据库变化，
     * 不体现在 session 状态流里）。
     *
     * 顺序是“先查库、后读状态流”：两个调用方并发时，后发布的那次至少看到的是查库之后的
     * 记录状态。反过来的顺序（先读 Idle、再查库）会让冷启动开始记录时的那次刷新以
     * `recording=false` 收尾，把刚发布的“停止轨迹”覆盖成“继续上次”。
     */
    suspend fun refresh(context: Context, repository: TrackRepository) = refreshMutex.withLock {
        val unfinished = runCatching { repository.findUnfinished() }.getOrNull()
        val session = repository.session.value
        val recording = session is TrackSessionState.Recording || session == TrackSessionState.Stopping
        // 记录中的会话自己也满足“未结束”，必须排除，否则记录中会同时出现“停止”和“继续”
        publish(context, recording, leftover = !recording && unfinished != null)
    }

    /** 按给定状态登记快捷方式；重复调用幂等（同 id 覆盖）。 */
    fun publish(context: Context, recording: Boolean, leftover: Boolean) {
        val shortcuts = buildList {
            add(shortcut(context, ID_START_TRACK, MainActivity.ACTION_START_TRACK))
            if (recording) {
                add(shortcut(context, ID_STOP_TRACK, MainActivity.ACTION_STOP_TRACK))
            }
            if (leftover) {
                add(shortcut(context, ID_RESUME_TRACK, MainActivity.ACTION_RESUME_TRACK))
            }
        }
        runCatching {
            ShortcutManagerCompat.setDynamicShortcuts(context, shortcuts)
        }.exceptionOrNull()?.let { Timber.w(it, "登记桌面快捷方式失败") }
    }

    private fun shortcut(context: Context, id: String, action: String): ShortcutInfoCompat {
        val (shortLabel, longLabel, icon) = when (id) {
            ID_STOP_TRACK -> Triple(
                R.string.shortcut_stop_track,
                R.string.shortcut_stop_track_long,
                R.drawable.ic_shortcut_stop,
            )
            ID_RESUME_TRACK -> Triple(
                R.string.shortcut_resume_track,
                R.string.shortcut_resume_track_long,
                R.drawable.ic_shortcut_resume,
            )
            else -> Triple(
                R.string.shortcut_start_track,
                R.string.shortcut_start_track_long,
                R.drawable.ic_shortcut_track,
            )
        }
        // CLEAR_TOP | SINGLE_TOP 缺一不可：MainActivity 没声明 launchMode，默认 standard；
        // 设置页、轨迹详情页都是同一任务里盖在它上面的独立 Activity。只带 SINGLE_TOP 时
        // 它不在栈顶，照样会新起一个实例——任务栈里留下两个地图页，返回键先回到旧实例，
        // 旧实例的“后台 1 分钟退出”计时器也仍然挂着（第二个实例会按 Activity token 换一张
        // 地图，不一定崩，但两个地图页本身就不该存在）。
        // NEW_TASK 让“应用在后台”时把已有任务提到前台，而不是塞进桌面自己的任务栈。
        val intent = Intent(context, MainActivity::class.java)
            .setAction(action)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP,
            )
        return ShortcutInfoCompat.Builder(context, id)
            .setShortLabel(context.getString(shortLabel))
            .setLongLabel(context.getString(longLabel))
            .setIcon(IconCompat.createWithResource(context, icon))
            .setIntent(intent)
            .build()
    }
}
