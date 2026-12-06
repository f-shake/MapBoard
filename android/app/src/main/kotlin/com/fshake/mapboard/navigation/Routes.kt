package com.fshake.mapboard.navigation

import kotlinx.serialization.Serializable

/**
 * 类型安全路由。
 *
 * 只放与平台无关的路由对象。属性表**不再是一条路由**：它是地图页上的抽屉，
 * 这样筛选条件与页码不会因为一次“定位”就被导航销毁（A7 的 D12）。
 */

/** 主屏：地图。 */
@Serializable
data object MapRoute

/** 诊断页：版本、日志目录、崩溃状态与调试入口。 */
@Serializable
data object DiagnosticsRoute
