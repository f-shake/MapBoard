package com.fshake.mapboard.ui.map.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.arcgismaps.mapping.ArcGISMap
import com.arcgismaps.mapping.view.GraphicsOverlay
import com.arcgismaps.mapping.view.LocationDisplay
import com.arcgismaps.mapping.view.MapViewInteractionOptions
import com.arcgismaps.mapping.view.geometryeditor.GeometryEditor
import com.arcgismaps.toolkit.geoviewcompose.MapView
import com.arcgismaps.toolkit.geoviewcompose.MapViewProxy
import com.fshake.mapboard.contract.layers.MapViewExtent

/**
 * 地图视图的宿主：接 Compose 的 `MapView`，把视点/比例尺/点击转成回调。
 *
 * 水印：本 SDK 版本会把 “Licensed For Developer Use Only” 画在“某个角”上（实测右下、右上），
 * 这里用负 margin 的等价做法把上下各裁掉一截；裁剪量由 [WATERMARK_CROP_HEIGHT] 控制，
 * 不够就继续加大（每加一档，水印会往边上挪一点，直到整行出去）。
 *
 * 没有任何地图手势的业务判断：拖动、双指、双击都交给 SDK 内建，
 * 只有“单击”需要自己识别要素。
 */
@Composable
fun MapSurface(
    arcGISMap: ArcGISMap,
    canRotate: Boolean,
    locationDisplay: LocationDisplay,
    geometryEditor: GeometryEditor,
    graphicsOverlays: List<GraphicsOverlay>,
    onReady: (MapViewProxy) -> Unit,
    onExtent: (MapViewExtent?) -> Unit,
    onScale: (Double) -> Unit,
    onUnitsPerDip: (Double) -> Unit,
    onRotation: (Double) -> Unit,
    onTap: (Float, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val proxy = remember { MapViewProxy() }
    val interaction = remember(canRotate) {
        MapViewInteractionOptions().apply { isRotateEnabled = canRotate }
    }
    LaunchedEffect(proxy) { onReady(proxy) }

    Box(modifier = modifier.clipToBounds()) {
        MapView(
            arcGISMap = arcGISMap,
            modifier = Modifier
                .fillMaxSize()
                .negativeVerticalMargin(WATERMARK_CROP_HEIGHT),
            mapViewProxy = proxy,
            locationDisplay = locationDisplay,
            // 编辑器挂到 MapView 上才接管手势；实例由 MapScreen 建、经这里传下去
            geometryEditor = geometryEditor,
            graphicsOverlays = graphicsOverlays,
            mapViewInteractionOptions = interaction,
            isAttributionBarVisible = false,
            onVisibleAreaChanged = { polygon ->
                val extent = polygon.extent
                onExtent(
                    MapViewExtent(
                        xmin = extent.xMin,
                        ymin = extent.yMin,
                        xmax = extent.xMax,
                        ymax = extent.yMax,
                        wkid = WEB_MERCATOR_WKID,
                        latestWkid = null,
                    ),
                )
            },
            onMapScaleChanged = onScale,
            onUnitsPerDipChanged = onUnitsPerDip,
            onMapRotationChanged = onRotation,
            onSingleTapConfirmed = { event ->
                onTap(event.screenCoordinate.x.toFloat(), event.screenCoordinate.y.toFloat())
            },
        )
    }
}

/** 上下各裁掉的高度。水印约 36sp 高，先从 72dp 试；不够再加。 */
private val WATERMARK_CROP_HEIGHT = 72.dp

/**
 * 水印裁剪（供本文件的地图与轨迹详情页的预览图共用）。
 *
 * 直接写成 `internal` 而不是再复制一份：两处用不同的裁剪量，水印就会在一张图上被裁掉、
 * 在另一张图上露出来，而“露出来”这件事在截图导出时最刺眼。
 */
internal fun Modifier.watermarkVerticalCrop(extra: Dp = WATERMARK_CROP_HEIGHT): Modifier =
    negativeVerticalMargin(extra)

/**
 * 负 margin 的等价实现：放宽 [maxHeight] 让子视图量得更高，再把容器高度报回原值、内容上移。
 *
 * 直接用 `offset` 只会平移、不会让子视图变大（水印跟着平移，仍在可视区）。
 *
 * 裁多少就是多少，不按容器高度设比例上限：预览图那块本来就只有 180dp 高，按比例收窄会先
 * 把水印裁不干净，而水印才是这里唯一要解决的问题。
 */
private fun Modifier.negativeVerticalMargin(extra: Dp): Modifier = this.layout { measurable, constraints ->
    val extraPx = extra.roundToPx()
    val relaxed = constraints.copy(maxHeight = constraints.maxHeight + extraPx * 2)
    val placeable = measurable.measure(relaxed)
    layout(placeable.width, constraints.maxHeight) {
        placeable.place(0, -extraPx)
    }
}

private const val WEB_MERCATOR_WKID = 102100
