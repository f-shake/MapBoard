package com.fshake.mapboard.domain.map

import com.fshake.mapboard.contract.layers.MapViewExtent

/**
 * 地图视点的记忆策略：哪一种“范围”算用户真正看过的位置，视图换代之后恢复什么。
 *
 * 存在的理由是一次实测缺陷（2026-12-12，小米14）：轨迹记录期间回到地图页，地图闪一下
 * 重新加载，然后停在全世界，而不是离开前的位置。根因不在轨迹——`MapView` 换代之后视点
 * 没人恢复，而新视图在没有视点时默认显示世界范围；更糟的是恢复逻辑读的是“当前视点”，
 * 新视图第一帧报上来的世界范围会把它覆盖掉，退出时又把这个世界范围写回 `layers.json`，
 * 从此每次都停在世界范围。
 *
 * 所以本类守三条：
 * 1. **只有“看得见的位置”才进 [current]**：恢复落地前上报的世界级范围（[ExtentUnion.isPlausible]
 *    判为不可信）一律丢弃。
 * 2. **恢复目标单独排队**：视图还没挂上时请求的视点（冷启动的工程视点、轨迹缩放）记在
 *    [pending] 里，由 [onViewAttached] 取走一次，不会因为“后来用户又动了地图”而恢复到一个
 *    过期位置。
 * 3. **恢复期间 [current] 保持旧值**：界面问“我现在在哪”时，答案是用户离开时的地方，
 *    不是新视图的默认世界范围。
 *
 * 线程：与 `MapRuntime` 一样只在主线程调用，内部不加锁。本类不碰 Esri 类型、不做投影，
 * 所以能在 JVM 单测里钉死——Esri 对象在单测里造不出来。
 */
class ViewpointMemory {

    /**
     * 用户真正看到过的位置；`null` 表示还没有任何可信视点（首帧、没有工程视点）。
     *
     * 界面与 `saveState()` 都读它。恢复期间它保持恢复前的值（见类注释第 3 条）。
     */
    var current: MapViewExtent? = null
        private set

    /** 视图未挂上时请求的视点，等 [onViewAttached] 取走一次。 */
    private var pending: MapViewExtent? = null

    /** 恢复目标已经发出、还没落地：这段时间上报的范围要先甄别。 */
    private var restoring: Boolean = false

    /**
     * 视点已经在当前视图上生效（用户缩放/定位、工程视点、轨迹缩放）。
     *
     * 同时清掉排队目标：否则下一次视图换代会把用户后来挪开的位置再顶回这个旧请求。
     */
    fun remember(extent: MapViewExtent) {
        if (!ViewpointRules.isProjectable(extent)) {
            // 退化/坐标系认不出的视点不进记忆：否则下一次视图挂载会照它恢复，
            // 地图就停在零经度零纬度（2026-12-12 小米14 实测）
            return
        }
        current = extent
        pending = null
    }

    /**
     * 视点请求时视图还没挂上：记成待恢复目标，等 [onViewAttached] 补发。
     *
     * 与 [remember] 的区别只在“要不要排队”。两个都写 [current]：用户点名要去哪，界面就该
     * 认为现在在哪，哪怕地图还没画出来。
     */
    fun rememberForNextView(extent: MapViewExtent) {
        if (!ViewpointRules.isProjectable(extent)) {
            return
        }
        current = extent
        pending = extent
    }

    /**
     * 新视图挂上了：返回要恢复的目标（排队中的请求优先，否则是上次看到的位置）。
     *
     * 有目标就进入恢复态，直到第一个可信范围到达（[onExtentChanged]）。恢复失败**不**结束
     * 恢复态（见 [onRestoreFailed]）。返回 `null` 表示没什么可恢复的——首帧、也没有工程视点。
     */
    fun onViewAttached(): MapViewExtent? {
        val target = pending ?: current
        pending = null
        restoring = target != null
        return target
    }

    /**
     * 地图上报可视范围。
     *
     * 恢复态下先甄别：新视图在第一帧上报的是它的默认世界范围（跨度约四千万米），那不是
     * 用户的位置，不能顶掉 [current]；收到第一个可信范围才算恢复落地。
     */
    fun onExtentChanged(extent: MapViewExtent) {
        if (ViewpointRules.isDegenerate(extent)) {
            // 布局前的空范围（四个 0）之类不是“用户看过的位置”，既不认，也不解除恢复态
            return
        }
        if (restoring) {
            if (!ExtentUnion.isPlausible(extent)) {
                return
            }
            restoring = false
        }
        current = extent
    }

    /**
     * 恢复调用失败：画面会停在默认世界范围，但**不解除甄别**——世界级范围继续被挡在外面，
     * [current] 保持用户离开时的位置，下一次视图挂载还会再试。
     *
     * 不能在这里放开甄别：恢复失败恰恰意味着地图正停在默认世界范围，一旦放开，紧随其后的
     * 范围回调就会把这个世界范围写进 [current]，`saveState()` 再把它落盘——正是本类要消灭的
     * 现象。用户真的把地图缩到世界范围时，后续的可信范围会照常接管。
     */
    fun onRestoreFailed() {
        restoring = true
    }

    /**
     * 视图销毁：恢复态作废（下一个视图挂上会重新发起），[current] 原样保留。
     */
    fun onViewDetached() {
        restoring = false
    }
}
