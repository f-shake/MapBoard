package com.fshake.mapboard.ui.map.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fshake.mapboard.domain.tiles.ScaleText
import com.fshake.mapboard.ui.components.MbFloatSurface
import com.fshake.mapboard.ui.theme.MbSpacing

/**
 * 比例尺：一条线 + 距离文案 + `1:xxx`。
 *
 * SDK 的 compose toolkit 里没有 ScaleLine，所以自己画；
 * 长度用 `unitsPerDip` 算，不依赖设备 dpi 假设。
 *
 * 底板不在这里画：见 [ScaleBarScrim]——它和地图上其他浮层共用“表面色 + 细边框 + 2dp 阴影”
 * 那套令牌，比例尺不该是唯一一块没有阴影的浮层（用户 2026-12-07 指出）。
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
    Column(modifier = modifier) {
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
                .background(color, MaterialTheme.shapes.extraSmall),
        )
        Text(
            text = ratio,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontSize = 10.sp,
        )
    }
}

/**
 * 比例尺底板：与地图上其他浮层同一套外观。
 *
 * 以前这里只画了一块半透明底色（没有边框、没有阴影），压在卫星影像上薄得像贴纸；
 * 改用 [MbFloatSurface] 后，圆角、表面不透明度、细边框、2dp 阴影全部来自 `MbFloat` 令牌，
 * 和右侧缩放按钮、浮条保持一致。内边距仍按比例尺自己的 16dp/8dp 走。
 */
@Composable
fun ScaleBarScrim(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    MbFloatSurface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        contentPadding = PaddingValues(horizontal = MbSpacing.md, vertical = MbSpacing.sm),
    ) {
        content()
    }
}
