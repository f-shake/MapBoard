package com.fshake.mapboard.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.fshake.mapboard.ui.theme.MbFloat

/**
 * 地图浮层的统一底板。
 *
 * 为什么要细边框：底图是照片（卫星影像），纯半透明表面在浅色区域几乎看不见边界；
 * 一条 1dp 的 outlineVariant 让浮层在任何底图上都能被认出是一块“控件”，而不像地图上的
 * 标注。阴影只有 2dp——地图上已经有大量线条，重阴影会更乱。
 */
@Composable
fun MbFloatSurface(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.small,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val color = MaterialTheme.colorScheme.surface.copy(alpha = MbFloat.SURFACE_ALPHA)
    val border = BorderStroke(
        width = MbFloat.borderWidth,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
    )
    Surface(
        modifier = modifier,
        shape = shape,
        color = color,
        border = border,
        shadowElevation = MbFloat.elevation,
    ) {
        Column(modifier = Modifier.padding(contentPadding), content = content)
    }
}
