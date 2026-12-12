package com.fshake.mapboard.domain.map

import com.fshake.mapboard.contract.layers.MapViewExtent
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * 视点记忆的规则：世界范围不顶掉老位置、恢复目标只排队一次、恢复失败不污染保存值。
 *
 * 缺陷背景见 [ViewpointMemory] 的类注释：地图视图换代后停在全世界、而且世界范围被写回
 * `layers.json`，从此每次启动都回不到老位置。
 */
class ViewpointMemoryTest {

    /** Web Musker 的世界范围（`MapView` 在没设视点时的默认可视区）。 */
    private val world = extent(-20_037_508.0, -20_037_508.0, 20_037_508.0, 20_037_508.0)

    /** 街道级：宁波一带，跨度约 2 km。 */
    private val place = extent(13_500_000.0, 3_600_000.0, 13_502_000.0, 3_602_000.0)

    /** 比 [place] 稍大一点的另一个位置。 */
    private val otherPlace = extent(13_600_000.0, 3_700_000.0, 13_604_000.0, 3_704_000.0)

    @Test
    fun `world extent becomes current when nothing was saved before`() {
        val memory = ViewpointMemory()

        memory.onExtentChanged(world)

        assertEquals(world, memory.current, "没有更早的可信视点时，首帧的世界范围就是用户看到的位置")
    }

    @Test
    fun `attach returns null when there is nothing to restore`() {
        val memory = ViewpointMemory()

        assertNull(memory.onViewAttached(), "既没有保存值也没有排队请求时不该进入恢复态")
        memory.onExtentChanged(world)
        assertEquals(world, memory.current, "没有目标时世界范围照常记录，不能被恢复态误挡")
    }

    @Test
    fun `current keeps the old place while restoring`() {
        val memory = ViewpointMemory()
        memory.onExtentChanged(place)

        assertEquals(place, memory.onViewAttached(), "新视图应拿到上一次看到的位置")
        assertEquals(place, memory.current, "恢复还没落地时，界面问“在哪”要回答老位置")
    }

    @Test
    fun `world extent does not overwrite the saved place while restoring`() {
        val memory = ViewpointMemory()
        memory.onExtentChanged(place)
        memory.onViewAttached()

        memory.onExtentChanged(world)
        assertEquals(place, memory.current, "新视图第一帧的默认世界范围不能顶掉老位置")

        // 首帧之后重新布局、旋屏收尾都可能再报一次；恢复态一旦被第一次世界范围解除，
        // 第二次就会写进保存值，所以要连着挡两次。
        memory.onExtentChanged(world)
        assertEquals(place, memory.current, "恢复态不能只挡一次：第二次世界范围同样不能落进保存值")
    }

    @Test
    fun `first plausible extent ends restoring and is accepted`() {
        val memory = ViewpointMemory()
        memory.onExtentChanged(place)
        memory.onViewAttached()

        memory.onExtentChanged(otherPlace)
        assertEquals(otherPlace, memory.current, "恢复落地后的真实范围要接管保存值")

        memory.onExtentChanged(world)
        assertEquals(world, memory.current, "恢复结束之后，用户自己缩到世界范围照常记录")
    }

    @Test
    fun `explicit request wins and is consumed once`() {
        val memory = ViewpointMemory()
        memory.rememberForNextView(otherPlace)

        assertEquals(otherPlace, memory.onViewAttached(), "视图没挂上时排队的请求要补发")
        assertEquals(otherPlace, memory.current)

        memory.remember(place)
        assertEquals(place, memory.onViewAttached(), "已经生效的请求不能再排队，否则会把用户后来挪开的位置顶回去")
    }

    @Test
    fun `remember clears the queued request`() {
        val memory = ViewpointMemory()
        memory.rememberForNextView(otherPlace)

        memory.remember(place)

        assertEquals(place, memory.onViewAttached(), "排队目标必须被“已生效”覆盖，不能留着旧请求")
    }

    @Test
    fun `restore failure keeps the saved place and keeps rejecting world`() {
        val memory = ViewpointMemory()
        memory.onExtentChanged(place)
        memory.onViewAttached()

        memory.onRestoreFailed()
        assertEquals(place, memory.current, "恢复失败不能改写保存值：下一次挂载还要用它再试")

        memory.onExtentChanged(world)
        assertEquals(place, memory.current, "恢复失败后地图正停在默认世界范围，这时放开甄别就会把世界范围写进保存值")

        memory.onExtentChanged(otherPlace)
        assertEquals(otherPlace, memory.current, "用户真的挪到别处后，可信范围照常接管")
    }

    @Test
    fun `detach ends restoring but keeps the saved place`() {
        val memory = ViewpointMemory()
        memory.onExtentChanged(place)
        memory.onViewAttached()

        memory.onViewDetached()

        assertEquals(place, memory.current)
        assertEquals(place, memory.onViewAttached(), "下一个视图挂上时仍按老位置恢复")
    }

    @Test
    fun `detached then attached restores the same place again`() {
        val memory = ViewpointMemory()
        memory.onExtentChanged(place)
        memory.onViewAttached()
        memory.onViewDetached()

        assertEquals(place, memory.onViewAttached(), "连续两次重建都不能把老位置弄丢")
        assertEquals(place, memory.current)
    }

    @Test
    fun `degenerate extent never becomes the saved place`() {
        val memory = ViewpointMemory()

        memory.onExtentChanged(extent(0.0, 0.0, 0.0, 0.0))

        assertNull(memory.current, "零尺寸的范围不是“用户看过的位置”，不能进记忆")
        assertNull(memory.onViewAttached(), "也不该被当成恢复目标")
    }

    @Test
    fun `degenerate extent during restore does not end the restore state`() {
        val memory = ViewpointMemory()
        memory.onExtentChanged(place)
        memory.onViewAttached()

        memory.onExtentChanged(extent(0.0, 0.0, 0.0, 0.0))
        assertEquals(place, memory.current)

        memory.onExtentChanged(world)
        assertEquals(
            place,
            memory.current,
            "退化范围若把恢复态解除，紧随其后的世界范围就会落进保存值",
        )
    }

    @Test
    fun `degenerate queued request is ignored`() {
        val memory = ViewpointMemory()

        memory.rememberForNextView(extent(0.0, 0.0, 0.0, 0.0))

        assertNull(memory.current)
        assertNull(memory.onViewAttached(), "排队里的退化视点不能拿去恢复")
    }

    private fun extent(
        xmin: Double,
        ymin: Double,
        xmax: Double,
        ymax: Double,
    ): MapViewExtent = MapViewExtent(xmin, ymin, xmax, ymax, WKID, LATEST_WKID)

    private companion object {
        const val WKID = 102100
        const val LATEST_WKID = 3857
    }
}
