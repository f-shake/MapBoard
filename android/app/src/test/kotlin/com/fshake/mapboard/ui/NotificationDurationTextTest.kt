package com.fshake.mapboard.ui

import com.fshake.mapboard.R
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * 通知栏的用时只到分钟（用户 2026-12-08 要求）。
 *
 * 通知几十秒才重建一次，秒数在两条通知之间不会变；写进去既占位置又像“卡住了”。
 * 这里断言的是取整口径与文案资源，不依赖 Android 的字符串解析。
 */
class NotificationDurationTextTest {

    private fun text(millis: Long): UiText.Res = notificationDurationText(millis) as UiText.Res

    @Test
    fun `under one minute shows zero`() {
        assertEquals(R.string.track_duration_minutes, text(0).id)
        assertEquals(listOf<Any>(0), text(59_999).args)
        assertEquals(listOf<Any>(1), text(60_000).args)
    }

    @Test
    fun `hours and minutes are split without seconds`() {
        val oneHour = text(60 * 60_000L)
        assertEquals(R.string.track_duration_hours_minutes, oneHour.id)
        assertEquals(listOf<Any>(1, 0), oneHour.args)

        // 61 分 59 秒：秒数直接截掉，不四舍五入（通知写 1小时1分，不写 1小时2分）
        val mixed = text(61 * 60_000L + 59_000L)
        assertEquals(listOf<Any>(1, 1), mixed.args)
    }

    @Test
    fun `negatives never show negative time`() {
        // 系统时间被往回调时调用方可能算出负数，这里兜住 0。
        // 必须跨过一分钟：-30s 整除后本来就是 0，那样断言是恒真的，删掉 coerceAtLeast 也照样过
        assertEquals(listOf<Any>(0), text(-90_000L).args)
        assertEquals(listOf<Any>(0), text(-60_000L).args)
    }
}
