package com.fshake.mapboard.ui.track

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import java.time.Instant
import kotlinx.coroutines.delay

/**
 * 记录用时（毫秒）：库里的用时与墙钟差取大的那个。
 *
 * 为什么不能只用库里的用时：它是“最后一个落库点 − 会话开始”，而 GPS 停更（进隧道、室内、
 * 静止被过滤）时点不再落库，于是数字会冻住——用户看到的“记录中 12:03”其实是十分钟前的 12:03。
 * 用户 2026-12-06 指出的正是这一处：气泡与底栏的用时应该每秒都在走。
 *
 * 为什么取 max 而不是直接用墙钟差：录音期间用户改过系统时间（或时区）时墙钟会跳，
 * 而库里的数字是唯一的既成事实。取大的那个保证**永不倒退**，也保证 GPS 正常时两者一致。
 *
 * 抽成纯函数是为了能在 JVM 单测里直接断言，不必去摆弄 Compose 的重组。
 */
fun recordingDurationMillis(
    statsDurationMillis: Long,
    startedAtUtc: Instant?,
    nowMillis: Long,
): Long {
    val wall = startedAtUtc
        ?.let { (nowMillis - it.toEpochMilli()).coerceAtLeast(0L) }
        ?: 0L
    return maxOf(statsDurationMillis, wall)
}

/**
 * 记录中的时钟：用时与“此刻”一起给出。
 *
 * 为什么把“现在”也带出来：气泡除了用时还要判断“最近一次定位多久没来了”，两者都按秒刷新；
 * 各起一个定时器会让整页每秒重组两次。一个时钟喂两处，两处的时间口径也一致。
 */
data class RecordingClock(
    val durationMillis: Long,
    val nowMillis: Long,
)

/**
 * 记录中的用时，每秒重算一次；不在记录时返回 null。
 *
 * 为什么“有没有点”不再影响返回：用户 2026-12-06 明确要求**计时与是否定位到无关**——
 * 点下“开始记录”之后哪怕还在等第一颗卫星，数字也该一秒一秒地走，否则界面看起来像没启动。
 * “还没定位”这件事由第二条状态文字（“等待定位…”）去说明，不该拿数字停住来表达。
 *
 * [statsDurationMillis] 与 [startedAtUtc] 都来自仓储：前者每落一个点刷新一次，
 * 后者是会话开始时刻。
 */
@Composable
fun rememberRecordingClock(
    recording: Boolean,
    statsDurationMillis: Long,
    startedAtUtc: Instant?,
    intervalMillis: Long = TICK_INTERVAL_MILLIS,
): RecordingClock? {
    if (!recording) {
        return null
    }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(startedAtUtc, intervalMillis) {
        // 先对齐一次再进循环：刚进记录时不必等满一个周期才显示第一个数字
        now = System.currentTimeMillis()
        while (true) {
            delay(intervalMillis)
            now = System.currentTimeMillis()
        }
    }
    return RecordingClock(
        durationMillis = recordingDurationMillis(statsDurationMillis, startedAtUtc, now),
        nowMillis = now,
    )
}

/**
 * 最近一次定位距今多少秒；还没到 [staleAfterMillis] 返回 null。
 *
 * 为什么要单独算它：记录中“里程不动”有两种原因——人没动，或者系统把定位掐了。
 * 前者正常，后者意味着这一趟白记。界面必须能说出“定位已经 N 秒没更新”，
 * 否则用户只会看到一串不动的数字（2026-12-07 小米14 实测：锁屏三分钟 2 米）。
 *
 * 抽成纯函数是为了能在 JVM 单测里断言阈值与取整，不必摆弄 Compose。
 */
fun staleFixSeconds(
    fixTimeMillis: Long?,
    nowMillis: Long,
    staleAfterMillis: Long = FIX_STALE_AFTER_MILLIS,
): Long? {
    if (fixTimeMillis == null) {
        return null
    }
    val ageMillis = nowMillis - fixTimeMillis
    if (ageMillis < staleAfterMillis) {
        return null
    }
    return ageMillis / 1_000L
}

/** 一秒一跳：用时只显示到秒，比这更密没有意义，还会让整页每秒重组多次。 */
private const val TICK_INTERVAL_MILLIS = 1_000L

/** 定位“陈旧”的门槛：采样本该每秒一颗，15 秒一颗都没有就已经不正常了。 */
const val FIX_STALE_AFTER_MILLIS: Long = 15_000L
