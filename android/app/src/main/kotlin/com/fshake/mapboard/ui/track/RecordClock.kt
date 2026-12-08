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
 * 通知栏的用时也用它：同一条轨迹在气泡、底栏、抽屉、通知里必须是同一个数。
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
 * 记录中的用时，每秒重算一次；不在记录时返回 null。
 *
 * 为什么“有没有点”不再影响返回：用户 2026-12-06 明确要求**计时与是否定位到无关**——
 * 点下“开始记录”之后哪怕还在等第一颗卫星，数字也该一秒一秒地走，否则界面看起来像没启动。
 * “还没定位”这件事由第二条状态文字（“等待定位…”）去说明，不该拿数字停住来表达。
 *
 * [statsDurationMillis] 与 [startedAtUtc] 都来自仓储：前者每落一个点刷新一次，
 * 后者是会话开始时刻。
 *
 * 2026-12-08 起不再顺带给出“此刻”：气泡上那条“定位已 N 秒未更新”被用户要求去掉了
 * （地铁里本来就没信号，提示等于噪音），没有第二个消费方，就只回一个用时。
 */
@Composable
fun rememberRecordingClock(
    recording: Boolean,
    statsDurationMillis: Long,
    startedAtUtc: Instant?,
    intervalMillis: Long = TICK_INTERVAL_MILLIS,
): Long? {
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
    return recordingDurationMillis(statsDurationMillis, startedAtUtc, now)
}

/** 一秒一跳：用时只显示到秒，比这更密没有意义，还会让整页每秒重组多次。 */
private const val TICK_INTERVAL_MILLIS = 1_000L
