package com.fshake.mapboard.domain.track

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * 叠层分段规则：什么时候接在当前折线后面、什么时候共享边界点、什么时候干脆断开。
 *
 * 这些用例守的是两条曾经在设备上出过事的规则：色级交界处不能留缺口，
 * 换定位来源的地方不能连线（两个来源差着几公里，连起来是一条假线）。
 */
class TrackRunPlanTest {

    @Test
    fun firstPointAlwaysStartsARun() {
        assertEquals(RunBoundary.BREAK, TrackRunPlan.boundary(level = 5, runLevel = null, segmentStart = false))
    }

    @Test
    fun sameLevelContinuesCurrentRun() {
        assertEquals(RunBoundary.CONTINUE, TrackRunPlan.boundary(level = 5, runLevel = 5, segmentStart = false))
    }

    @Test
    fun levelChangeSharesTheBoundaryPoint() {
        assertEquals(
            RunBoundary.SHARE_PREVIOUS,
            TrackRunPlan.boundary(level = 6, runLevel = 5, segmentStart = false),
        )
    }

    @Test
    fun segmentStartBreaksEvenWhenLevelIsUnchanged() {
        assertEquals(RunBoundary.BREAK, TrackRunPlan.boundary(level = 5, runLevel = 5, segmentStart = true))
    }

    @Test
    fun segmentStartWinsOverLevelChange() {
        // 换了来源又要换色级：必须断开，不能共享边界点，否则两点之间还是会连出一条直线
        assertEquals(RunBoundary.BREAK, TrackRunPlan.boundary(level = 7, runLevel = 5, segmentStart = true))
    }
}
