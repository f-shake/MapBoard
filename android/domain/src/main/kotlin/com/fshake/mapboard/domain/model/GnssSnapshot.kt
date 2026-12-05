package com.fshake.mapboard.domain.model

/**
 * GNSS 卫星状态的一次快照。
 *
 * 只保留两个数：系统里看得见的卫星数（in view）与真正参与定位解算的数（used in fix）。
 * 界面显示“定解 / 可视”，与原 MAUI 版一致。这是纯展示数据，不参与采点判定——卫星数多
 * 不代表定位准，真正决定落不落库的是 [LocationSample.accuracyMeters]。
 */
data class GnssSnapshot(
    val satellitesInView: Int,
    val satellitesInFix: Int,
)
