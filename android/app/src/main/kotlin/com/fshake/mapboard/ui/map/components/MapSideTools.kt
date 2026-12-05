package com.fshake.mapboard.ui.map.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.fshake.mapboard.R
import com.fshake.mapboard.ui.components.MbIcon
import com.fshake.mapboard.ui.theme.MbFloat

/**
 * 地图右侧的悬浮地图操作：放大、缩小、定位，靠右下摆放。
 *
 * 照原 MAUI 版的形态：42dp 方块、圆角 4、浅色底加阴影——“定位”与上面两个之间留一段
 * 空隙，误触时不会连点。九个面板功能已经移到 [MapBottomBar]，这里只留与地图手势配套的
 * 三个，右侧因此不再是一整条白块。
 *
 * 放大/缩小的长按加速保留（单点 ×3、长按 ×10）。
 */
@Composable
fun MapSideTools(
    onZoomIn: () -> Unit,
    onZoomInFast: () -> Unit,
    onZoomOut: () -> Unit,
    onZoomOutFast: () -> Unit,
    onLocate: () -> Unit,
    onLocateLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SideToolButton(
            icon = Icons.Outlined.Add,
            description = stringResource(R.string.map_action_zoom_in),
            onClick = onZoomIn,
            onLongClick = onZoomInFast,
        )
        Spacer(modifier = Modifier.height(SIDE_GAP))
        SideToolButton(
            icon = Icons.Outlined.Remove,
            description = stringResource(R.string.map_action_zoom_out),
            onClick = onZoomOut,
            onLongClick = onZoomOutFast,
        )
        // 定位与缩放之间拉开距离：野外单手操作时它是最容易误触的一个
        Spacer(modifier = Modifier.height(LOCATE_GAP))
        SideToolButton(
            icon = Icons.Outlined.MyLocation,
            description = stringResource(R.string.map_action_locate),
            onClick = onLocate,
            // 原版长按定位弹“定位 / 导航 / 指南针”三选，单击 = 定位（跟随）
            onLongClick = onLocateLongClick,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SideToolButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    Surface(
        modifier = Modifier
            .size(SIDE_BUTTON_SIZE)
            .semantics { contentDescription = description }
            .combinedClickable(
                interactionSource = interaction,
                indication = ripple(),
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        // 圆角走主题档位（这一档是 4dp）：组件里自写形状会让“一套圆角语言”慢慢散掉，
        // 有源码守卫单测盯着这一条
        shape = MaterialTheme.shapes.extraSmall,
        color = MaterialTheme.colorScheme.surface.copy(alpha = MbFloat.SURFACE_ALPHA),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        shadowElevation = 2.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            MbIcon(imageVector = icon, contentDescription = null)
        }
    }
}

private val SIDE_BUTTON_SIZE = 42.dp
private val SIDE_GAP = 8.dp
private val LOCATE_GAP = 24.dp
