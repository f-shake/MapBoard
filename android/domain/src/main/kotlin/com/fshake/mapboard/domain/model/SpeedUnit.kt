package com.fshake.mapboard.domain.model

/**
 * 速度的显示单位。
 *
 * 只影响界面文案：库里始终存 m/s（`track_point.speed_mps`）。
 * GPX 的点级扩展里也会写一份（见 `TrackGpxExtensions`，A4.1 起）。
 * 原 MAUI 版浮条同时给两种单位（`x.x m/s, y.y km/h`），新客户端改成“按设置给一种”，
 * 一个数字旁边挂两个单位只会更难读。
 */
enum class SpeedUnit {
    KILOMETERS_PER_HOUR,
    METERS_PER_SECOND,
}
