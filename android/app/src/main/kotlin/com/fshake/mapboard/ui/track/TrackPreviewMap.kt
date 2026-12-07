package com.fshake.mapboard.ui.track

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import com.arcgismaps.mapping.view.MapViewInteractionOptions
import com.arcgismaps.toolkit.geoviewcompose.MapView
import com.arcgismaps.toolkit.geoviewcompose.MapViewProxy
import com.fshake.mapboard.data.map.TrackPreviewSession
import com.fshake.mapboard.ui.map.components.watermarkVerticalCrop

/**
 * 轨迹详情页里的预览地图。
 *
 * 它是一个真的 `MapView`（独立的地图对象与叠加层，见 `TrackPreviewFactory`），但**只用来
 * 回答“这条线在哪”**：手势全部关掉——页面要纵向滚动，一块能拖的地图会把滚动抢走
 * （用户 2026-12-07 裁决 Q8A）。要点：主地图那套水印裁剪要一起用上，否则这张小图上会盖着
 * 一行 “Licensed For Developer Use Only”，导出成图片后更显眼。
 */
@Composable
fun TrackPreviewMap(
    session: TrackPreviewSession,
    modifier: Modifier = Modifier,
    zoomSignal: Int = 0,
) {
    val proxy = remember { MapViewProxy() }
    val interaction = remember {
        MapViewInteractionOptions().apply {
            isPanEnabled = false
            isZoomEnabled = false
            isRotateEnabled = false
        }
    }
    // 缩放到整条轨迹：点是在视图挂上代理之后才画进去的，所以用 zoomSignal 再触发一次
    LaunchedEffect(session, proxy, zoomSignal) {
        session.zoomToTrack(proxy)
    }
    MapView(
        arcGISMap = session.map,
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .watermarkVerticalCrop(),
        mapViewProxy = proxy,
        graphicsOverlays = listOf(session.overlay),
        mapViewInteractionOptions = interaction,
        isAttributionBarVisible = false,
    )
}
