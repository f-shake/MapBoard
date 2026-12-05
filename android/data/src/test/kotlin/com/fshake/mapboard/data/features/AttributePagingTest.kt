package com.fshake.mapboard.data.features

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** 分页算式：offset 计算与越界夹取。 */
class AttributePagingTest {

    @Test
    fun offsetIsPageTimesSize() {
        assertEquals(0, AttributePaging.offset(0, 50))
        assertEquals(100, AttributePaging.offset(2, 50))
    }

    @Test
    fun pageCountRoundsUp() {
        assertEquals(0, AttributePaging.pageCount(0, 50))
        assertEquals(1, AttributePaging.pageCount(1, 50))
        assertEquals(3, AttributePaging.pageCount(101, 50))
    }

    @Test
    fun clampAboveLastPage() {
        assertEquals(2, AttributePaging.clampPage(9, total = 101, pageSize = 50))
    }

    @Test
    fun clampNegativeAndEmpty() {
        assertEquals(0, AttributePaging.clampPage(-3, total = 10, pageSize = 50))
        assertEquals(0, AttributePaging.clampPage(5, total = 0, pageSize = 50))
    }
}
