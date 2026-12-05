package com.fshake.mapboard.data.features

/**
 * 属性表分页的算式（纯函数，方便单测边界）。
 *
 * Esri 的 `QueryParameters` 只有 `resultOffset` 与 `maxFeatures`，没有“每页条数”这一项，
 * 所以 offset 必须自己算；页码越界（属主删除要素后总数变少）也要夹回合法范围。
 */
object AttributePaging {

    fun offset(pageIndex: Int, pageSize: Int): Int {
        require(pageSize > 0) { "每页条数必须为正：$pageSize" }
        return pageIndex.coerceAtLeast(0) * pageSize
    }

    fun pageCount(total: Long, pageSize: Int): Int {
        require(pageSize > 0) { "每页条数必须为正：$pageSize" }
        if (total <= 0) {
            return 0
        }
        return ((total + pageSize - 1) / pageSize).toInt()
    }

    /** 页码越界时夹到最后一页；表为空时回到 0。 */
    fun clampPage(pageIndex: Int, total: Long, pageSize: Int): Int {
        val count = pageCount(total, pageSize)
        if (count == 0) {
            return 0
        }
        return pageIndex.coerceIn(0, count - 1)
    }
}
