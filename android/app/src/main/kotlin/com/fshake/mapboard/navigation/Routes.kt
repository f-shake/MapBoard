package com.fshake.mapboard.navigation

import kotlinx.serialization.Serializable

/**
 * 类型安全路由。
 *
 * 只放与平台无关的路由对象；属性表路由带两个参数（图层 id 与显示名），
 * 名字一并传过去是为了标题不必再查一次图层列表。
 */

/** 主屏：地图（或空状态）。 */
@Serializable
data object MapRoute

/** 诊断页：版本、日志目录、崩溃状态与调试入口。 */
@Serializable
data object DiagnosticsRoute

/** 设置页：地图最小设置集。 */
@Serializable
data object SettingsRoute

/** 属性表（只读）。 */
@Serializable
data class AttributeTableRoute(val layerId: String, val layerName: String)
