package com.fshake.mapboard.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.fshake.mapboard.ui.theme.MbControl

/**
 * 应用内唯一的图标入口。
 *
 * 只收 [ImageVector] 而不是字符串资源：图标全部来自 `Icons.Outlined.*`，统一 24dp 与当前
 * 内容色。想要换一套图标（例如以后换成自绘线稿），改这里一处即可，不必在每个调用点搜
 * `Icons.`。
 */
@Composable
fun MbIcon(
    imageVector: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    Icon(
        imageVector = imageVector,
        contentDescription = contentDescription,
        tint = tint,
        modifier = modifier.size(MbControl.iconSize),
    )
}
