package com.fshake.mapboard.domain.model

import com.fshake.mapboard.contract.layers.MapViewExtent

/**
 * 地图的瞬时状态（比例尺、旋转、比例尺换算用的每 dp 地图单位、当前范围）。
 *
 * 只给界面做展示用（比例尺、指北针），不参与业务判断，所以全部可缺省：
 * 地图还没就绪时 [scale] 为 0，界面据此显示占位。
 */
data class MapSnapshot(
    val scale: Double = 0.0,
    val rotation: Double = 0.0,
    val unitsPerDip: Double = 0.0,
    val extent: MapViewExtent? = null,
)
