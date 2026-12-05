package com.fshake.mapboard.ui.map.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.fshake.mapboard.R
import com.fshake.mapboard.domain.model.TrackStats
import com.fshake.mapboard.ui.resolve
import com.fshake.mapboard.ui.theme.MbSpacing
import com.fshake.mapboard.ui.trackDistanceText
import com.fshake.mapboard.ui.trackDurationText
import com.fshake.mapboard.ui.trackSpeedText

/**
 * 记录中地图右下角的紧凑浮条：用时 · 里程 · 当前速度 + 停止。
 *
 * 不打开抽屉也能看到“还在记、走了多远、现在多快”。点空白处展开抽屉（[onOpen]）；
 * 停止是独立按钮，不会连带触发展开。`recording` 为假时整条不显示——空闲时它没有任何信息量，
 * 留在屏幕上只会挡住地图。
 *
 * 还没拿到第一个定位点时显示“等待定位…”而不是“00:00:00 · 0.0 m”：
 * 后者看起来像记录坏了。
 */
@Composable
fun TrackBar(
    stats: TrackStats?,
    recording: Boolean,
    onOpen: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!recording) {
        return
    }

    val value = stats
    val detail = if (value == null || value.pointCount == 0) {
        stringResource(R.string.track_state_waiting)
    } else {
        // 文案统一走 Formatters：单位与阈值只在一个地方定义，浮条、抽屉、通知三处才一致
        listOf(
            trackDurationText(value.durationMillis),
            trackDistanceText(value.distanceMeters).resolve(),
            trackSpeedText(value.currentSpeedMps).resolve(),
        ).joinToString(SEPARATOR)
    }

    Surface(
        modifier = modifier.clickable(onClick = onOpen),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        shadowElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier.padding(start = MbSpacing.sm, end = MbSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = detail,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(end = MbSpacing.sm),
            )
            TextButton(onClick = onStop) {
                Text(stringResource(R.string.track_action_stop))
            }
        }
    }
}

private const val SEPARATOR = " · "
