package com.fshake.mapboard.spike

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.arcgismaps.toolkit.geoviewcompose.MapView
import com.arcgismaps.toolkit.geoviewcompose.MapViewProxy
import java.io.File

/**
 * A1 地图探针（仅 debug）。
 *
 * 主路径用官方 `geoview-compose` 的 `MapView`（A1 计划 §2.11、架构 §5 已裁决），
 * 不用 `AndroidView` 包原生 `MapView`：本屏需要的命令式能力（identify、缩放、比例尺回读）
 * 都在 `MapViewProxy` 与回调参数里，用 Compose 版才能顺带证伪“Esri + Compose 1.11 是否兼容”
 * 这个 A1 最想回答的问题。若这里白屏/崩溃，按计划先降 Compose BOM，再考虑把本屏换成 AndroidView。
 *
 * 不写 ViewModel 之外的业务抽象；探针只用官方 API：Geodatabase / FeatureLayer / ArcGISMap /
 * MapViewProxy / identifyLayers / setViewpointGeometry / setViewpointScale。
 */
@Composable
fun MapSpikeScreen(
    databaseFile: File,
    spikeViewModel: SpikeViewModel = viewModel(),
) {
    // proxy 只在这里创建一次；不要放进 remember(key) 里随状态变化重建，否则会重新绑定 MapView。
    val proxy = remember { MapViewProxy() }
    val status = spikeViewModel.status

    LaunchedEffect(databaseFile) {
        spikeViewModel.prepare(databaseFile)
    }

    SpikeTheme {
        // 用 Scaffold 的 innerPadding 消费系统栏内边距：targetSdk 36 下 edge-to-edge 是默认行为，
        // 不消费会让地图盖住状态栏（B10.2 在 MAUI 上踩过同类坑）。
        Scaffold { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(12.dp),
            ) {
                Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    MapView(
                        arcGISMap = spikeViewModel.arcGISMap,
                        modifier = Modifier.fillMaxSize(),
                        mapViewProxy = proxy,
                        onMapScaleChanged = spikeViewModel::onMapScaleChanged,
                        onSingleTapConfirmed = { event ->
                            // identify 的 tolerance 是 Dp（geoview-compose 的 proxy 版本），不是像素。
                            spikeViewModel.identify(proxy, event.screenCoordinate, 10.dp)
                        },
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "地图探针（仅调试）",
                    style = MaterialTheme.typography.titleMedium,
                )

                Spacer(modifier = Modifier.height(4.dp))
                StatusPanel(status = status)

                Spacer(modifier = Modifier.height(4.dp))
                OutlinedButton(onClick = spikeViewModel::openAndLoad) {
                    Text(text = "打开库并加载 3 个图层")
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { spikeViewModel.zoomToFirstLayer(proxy) },
                        enabled = status.canZoom,
                    ) {
                        Text(text = "缩放到第 1 层范围")
                    }
                    OutlinedButton(
                        onClick = { spikeViewModel.zoomIn(proxy) },
                        enabled = status.canZoom,
                    ) {
                        Text(text = "再放大 3 倍")
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusPanel(status: SpikeStatus, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 220.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        status.lines.forEach { line ->
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
                Text(
                    text = line.label,
                    modifier = Modifier.width(96.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = line.value,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (line.isError) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
            }
        }
        status.hints.forEach { hint ->
            Text(
                text = hint,
                modifier = Modifier.padding(top = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 探针自己的最小主题：只保留墨绿主色，深色跟随系统；debug 屏不需要完整的设计系统。 */
@Composable
private fun SpikeTheme(content: @Composable () -> Unit) {
    val colorScheme = if (isSystemInDarkTheme()) {
        darkColorScheme()
    } else {
        lightColorScheme(primary = Color(0xFF1D8348))
    }
    MaterialTheme(colorScheme = colorScheme, content = content)
}
