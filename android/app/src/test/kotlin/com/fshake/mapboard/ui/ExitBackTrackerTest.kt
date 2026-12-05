package com.fshake.mapboard.ui

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ExitBackTrackerTest {

    private var clock = 0L
    private val tracker = ExitBackTracker(now = { clock })

    @Test
    fun firstPressOnlyAsksForConfirmation() {
        clock = 1_000L

        assertFalse(tracker.onBackPressed(), "第一次按返回不应直接退出")
    }

    @Test
    fun secondPressWithinWindowExits() {
        clock = 1_000L
        tracker.onBackPressed()

        clock = 2_000L

        assertTrue(tracker.onBackPressed(), "两秒内再按应退出")
    }

    @Test
    fun secondPressAfterWindowAsksAgain() {
        clock = 1_000L
        tracker.onBackPressed()

        clock = 4_000L

        assertFalse(tracker.onBackPressed(), "超过两秒要重新提示")
    }

    @Test
    fun exitResetsCounter() {
        clock = 1_000L
        tracker.onBackPressed()
        clock = 1_500L
        assertTrue(tracker.onBackPressed())

        clock = 2_000L

        assertFalse(tracker.onBackPressed(), "退出过一次之后应重新从提示开始")
    }
}
