package com.fshake.mapboard.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.fshake.mapboard.R

/**
 * 点中轨迹点之后的信息气泡。
 *
 * 为什么不复用底部“选中要素”摘要卡：那个位置属于图层要素的选择，轨迹点是一个临时查询，
 * 放同一个位置会让用户以为“选中的是图层要素”。气泡锚在点击点上方，点空白就消失，
 * 语义是“看这一个点”，不改变任何选择状态。
 *
 * [rows] 是“标签 → 值”，由调用方格式化好；本组件只管排版，不碰领域模型。
 */
@Composable
fun MbCallout(
    title: String,
    rows: List<Pair<String, String>>,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    MbFloatSurface(
        modifier = modifier.widthIn(max = 240.dp),
        contentPadding = PaddingValues(start = 12.dp, top = 8.dp, end = 4.dp, bottom = 10.dp),
        shape = MaterialTheme.shapes.medium,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            // 关闭按钮不用 IconButton：它的最小触控区是 48dp，会把气泡标题行撑得比内容还高
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                MbIcon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.action_close),
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Column(
            modifier = Modifier.padding(top = 2.dp, end = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            rows.forEach { (label, value) ->
                Row {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.widthIn(min = 56.dp).padding(end = 8.dp),
                    )
                    Text(
                        text = value,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}
