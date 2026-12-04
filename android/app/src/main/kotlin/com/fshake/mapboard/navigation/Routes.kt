package com.fshake.mapboard.navigation

import kotlinx.serialization.Serializable

/**
 * 类型安全路由。
 *
 * 只放字符串无关的路由对象；带参数的页面在 A2 再加（例如工程 ID）。
 * 调试用的探针路由由 debug 源集自己声明，经 [DebugNavEntry] 接入。
 */

/** 主屏：A1 是占位页，A2 换成真地图。 */
@Serializable
data object MapRoute

/** 诊断页：版本、日志目录、崩溃状态与调试入口。 */
@Serializable
data object DiagnosticsRoute
