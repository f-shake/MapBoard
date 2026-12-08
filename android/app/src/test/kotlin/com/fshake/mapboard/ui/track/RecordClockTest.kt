package com.fshake.mapboard.ui.track

import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * 记录用时的口径：库里的用时与墙钟差取大的那个。
 *
 * 这条规则是 D1 的核心——GPS 停更时库里的数字会冻住，而墙钟仍在走；
 * 系统时间被改小时墙钟会跳，而库里的数字是既成事实。两者取大，两个坑都躲开。
 */
class RecordClockTest {

    private val start = Instant.parse("2026-12-06T06:00:00Z")
    private val startMillis = start.toEpochMilli()

    @Test
    fun `wall clock drives the value while recording`() {
        // 库里最后落点在 30 秒前，墙钟已经过去 42 秒：用户看到的是 42 秒
        val value = recordingDurationMillis(
            statsDurationMillis = 30_000,
            startedAtUtc = start,
            nowMillis = startMillis + 42_000,
        )

        assertEquals(42_000, value)
    }

    @Test
    fun `stalled gps keeps counting`() {
        // 一颗点都没再落库：库里的用时停在 10 秒，但墙钟走了 90 秒
        val value = recordingDurationMillis(10_000, start, startMillis + 90_000)

        assertEquals(90_000, value, "GPS 停更时数字必须继续走，否则用户以为记录已经停了")
    }

    @Test
    fun `clock set backwards does not rewind the number`() {
        // 用户把系统时间往回调：墙钟差算出来是负的，此时只能信库里的数字
        val value = recordingDurationMillis(120_000, start, startMillis - 60_000)

        assertEquals(120_000, value, "用时不能倒退")
    }

    @Test
    fun `missing start time falls back to stored statistics`() {
        val value = recordingDurationMillis(15_000, null, startMillis + 999_000)

        assertEquals(15_000, value)
    }

    @Test
    fun `zero state stays zero`() {
        assertEquals(0, recordingDurationMillis(0, start, startMillis))
    }
}
