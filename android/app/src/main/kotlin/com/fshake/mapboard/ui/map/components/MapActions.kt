package com.fshake.mapboard.ui.map.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.fshake.mapboard.R
import com.fshake.mapboard.ui.theme.MbSpacing

/**
 * 地图右侧的悬浮操作列。
 *
 * 只有文字、没有图标：Material 图标库不在依赖里，加一整个图标包只为六个按钮不值得；
 * 间距与圆角沿用主题，避免“一堆圆角卡片”的观感。
 *
 * 只有“＋”“－”两个按钮是无语义符号，所以给它们补 `contentDescription`，
 * 读屏才读得出“放大”“缩小”（文字本身的含义不走 TalkBack）。
 *
 * 按钮列可滚动：九个按钮约 460dp，手机横屏（1080×2400 竖起来是 411dp 高，横过来只剩
 * 三百多）与分屏会比它矮，硬挤会把最后几个压成 0 高、点不到。“首屏能点、其余能滚”
 * 比“全都露一半”好。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MapActions(
    onZoomIn: () -> Unit,
    onZoomInFast: () -> Unit,
    onZoomOut: () -> Unit,
    onZoomOutFast: () -> Unit,
    onZoomAll: () -> Unit,
    onLayers: () -> Unit,
    onBasemap: () -> Unit,
    onFiles: () -> Unit,
    onTrack: () -> Unit,
    onLocate: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .padding(MbSpacing.md)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.End,
    ) {
        ActionButton(
            text = "＋",
            contentDescription = stringResource(R.string.map_action_zoom_in),
            onClick = onZoomIn,
            onLongClick = onZoomInFast,
        )
        ActionButton(
            text = "－",
            contentDescription = stringResource(R.string.map_action_zoom_out),
            onClick = onZoomOut,
            onLongClick = onZoomOutFast,
        )
        ActionButton(text = stringResource(R.string.map_action_all), onClick = onZoomAll)
        ActionButton(text = stringResource(R.string.map_action_layers), onClick = onLayers)
        ActionButton(text = stringResource(R.string.map_action_basemap), onClick = onBasemap)
        ActionButton(text = stringResource(R.string.map_action_files), onClick = onFiles)
        ActionButton(text = stringResource(R.string.map_action_track), onClick = onTrack)
        ActionButton(text = stringResource(R.string.map_action_locate), onClick = onLocate)
        ActionButton(text = stringResource(R.string.map_action_settings), onClick = onSettings)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    onLongClick: (() -> Unit)? = null,
) {
    Surface(
        modifier = modifier
            .padding(vertical = MbSpacing.xs)
            .size(width = 48.dp, height = 40.dp)
            .then(
                if (contentDescription == null) {
                    Modifier
                } else {
                    Modifier.semantics { this.contentDescription = contentDescription }
                },
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        shadowElevation = 2.dp,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(vertical = MbSpacing.sm),
        )
    }
}
