package com.fshake.mapboard.ui.map.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fshake.mapboard.domain.tiles.ScaleText
import com.fshake.mapboard.ui.theme.MbCorners
import com.fshake.mapboard.ui.theme.MbSpacing

/**
 * 比例尺：一条线 + 距离文案 + `1:xxx`。
 *
 * SDK 的 compose toolkit 里没有 ScaleLine，所以自己画；
 * 长度用 `unitsPerDip` 算，不依赖设备 dpi 假设。
 */
@Composable
fun ScaleBar(
    unitsPerDip: Double,
    scale: Double,
    modifier: Modifier = Modifier,
) {
    val spec = ScaleText.bar(unitsPerDip)
    val ratio = ScaleText.ratio(scale)
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    if (spec.widthDp <= 0f) {
        return
    }
    Column(modifier = modifier.padding(horizontal = MbSpacing.md, vertical = MbSpacing.sm)) {
        Text(
            text = spec.label,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontSize = 11.sp,
        )
        Box(
            modifier = Modifier
                .padding(top = 2.dp)
                .width(spec.widthDp.dp)
                .height(2.dp)
                .background(color, RoundedCornerShape(MbCorners.extraSmall)),
        )
        Text(
            text = ratio,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontSize = 10.sp,
        )
    }
}

/** 半透明底衬：比例尺压在地图上时保证可读（纯裁剪版没有实心底条）。 */
@Composable
fun ScaleBarScrim(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier = modifier.background(
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
            shape = RoundedCornerShape(MbCorners.small),
        ),
    ) {
        content()
    }
}
