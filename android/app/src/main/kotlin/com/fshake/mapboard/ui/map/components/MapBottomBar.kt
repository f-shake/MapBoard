package com.fshake.mapboard.ui.map.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fshake.mapboard.R
import com.fshake.mapboard.ui.components.MbIcon
import com.fshake.mapboard.ui.theme.MbFloat
import com.fshake.mapboard.ui.theme.MbSpacing

/**
 * 地图底部功能栏：手机上是通栏，平板/横屏是右下角的悬浮胶囊。
 *
 * 为什么把面板类功能放底部：手机单手拿时拇指的舒适区在屏幕下半部，而右侧高处（原 A4
 * 那列九个按钮）要换手或伸指才够得到。地图操作（放大/缩小/定位）留在右侧悬浮，是因为
 * 它们与手势配合使用、按完立刻看地图，位置贴着地图边缘更顺手。
 *
 * [recording] 为真时“轨迹”这一项换成“记录中”状态：图标染主色、右上角一个绿点、
 * 下面那行小字换成实时用时。这是关掉记录气泡之后“仍在记录”的可见指示——不必在屏幕上
 * 再占一块地方。
 */
@Composable
fun MapBottomBar(
    recording: Boolean,
    recordDuration: String?,
    floating: Boolean,
    measuring: Boolean,
    onDraw: () -> Unit,
    onFiles: () -> Unit,
    onMeasure: () -> Unit,
    onSettings: () -> Unit,
    onTrack: () -> Unit,
    onZoomToLayer: () -> Unit,
    onLayers: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 顺序照原版底部工具条（`MainPage.xaml` 的 `grdBottom`）：导入、绘制、测量、设置、轨迹、
    // 缩放到、图层。A5 起补上原版第 2 位的“绘制”；底图设置挪进设置页（2026-12-06 用户要求）。
    val items = listOf(
        // 第一项是“文件”：打开 FTP、取应用文件夹里的地图包、或从系统里选一个。
        // 原来这里是“导入”，一点就直接拉系统选择器，把“传进来的包在哪”藏没了
        BottomItem(Icons.Outlined.Folder, stringResource(R.string.map_action_files), onFiles),
        BottomItem(Icons.Outlined.Edit, stringResource(R.string.map_action_draw), onDraw),
        BottomItem(
            icon = Icons.Outlined.Straighten,
            label = stringResource(R.string.map_action_measure),
            onClick = onMeasure,
            // 测量中把这一项点亮：用户点完地图要点回来才知道怎么结束
            highlighted = measuring,
        ),
        BottomItem(Icons.Outlined.Settings, stringResource(R.string.map_action_settings), onSettings),
        BottomItem(
            icon = Icons.Outlined.Timeline,
            // 记录中显示紧凑用时（`25:12` / `1:05:23`），没到第一个点时退回“记录中”三个字；
            // 绿点与主色是“还在记”的主指示，数字只是补一个“记了多久”
            label = if (recording) {
                recordDuration ?: stringResource(R.string.track_state_recording)
            } else {
                stringResource(R.string.map_action_track)
            },
            onClick = onTrack,
            highlighted = recording,
        ),
        // 8 项时“缩放到”三个字在 360dp 屏上没有余量，底栏用两字版；抽屉标题仍是“缩放到”
        BottomItem(Icons.Outlined.CenterFocusStrong, stringResource(R.string.map_action_zoom_short), onZoomToLayer),
        BottomItem(Icons.Outlined.Layers, stringResource(R.string.map_action_layers), onLayers),
    )

    if (floating) {
        Surface(
            modifier = modifier,
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface.copy(alpha = MbFloat.SURFACE_ALPHA),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
            shadowElevation = 4.dp,
        ) {
            Row(modifier = Modifier.padding(horizontal = MbSpacing.xs, vertical = MbSpacing.xs)) {
                items.forEach { item ->
                    BottomBarItem(item, Modifier.width(FLOATING_ITEM_WIDTH))
                }
            }
        }
    } else {
        // 通栏：背景延伸到手势条后面，内容用 navigationBarsPadding 躲开
        Surface(
            modifier = modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
            shape = RectangleShape,
        ) {
            Column {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        // 左右各让出 8dp：圆角屏（小米14）会把最左/最右两项压进屏幕圆弧里
                        .padding(horizontal = MbSpacing.sm)
                        .height(BOTTOM_BAR_HEIGHT),
                ) {
                    items.forEach { item ->
                        BottomBarItem(item, Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.BottomBarItem(item: BottomItem, modifier: Modifier) {
    val contentColor = if (item.highlighted) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Column(
        modifier = modifier
            .height(BOTTOM_BAR_HEIGHT)
            .clickable(onClick = item.onClick)
            .padding(vertical = MbSpacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box {
            MbIcon(
                imageVector = item.icon,
                contentDescription = item.label,
                tint = contentColor,
            )
            if (item.highlighted) {
                // 绿点压在图标右上角：关掉气泡后，这是“还在记录”的屏幕内指示
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(7.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                )
            }
        }
        Text(
            text = item.label,
            // 行高随 fontScale 缩放（14sp×1.25=17.5dp），所以容器高度也只能给下限：
            // 写死 16dp 会在字体放大时把汉字下缘裁掉（小米6 实测，A5 V19）
            style = MaterialTheme.typography.labelSmall.copy(lineHeight = 14.sp),
            color = contentColor,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier
                .heightIn(min = 16.dp)
                .padding(top = 1.dp),
        )
    }
}

private data class BottomItem(
    val icon: ImageVector,
    val label: String,
    val onClick: () -> Unit,
    val highlighted: Boolean = false,
)


/** 通栏高度（不含手势条内边距）。 */
val BOTTOM_BAR_HEIGHT = 56.dp

/** 平板胶囊里每一项的宽度。 */
private val FLOATING_ITEM_WIDTH = 58.dp
