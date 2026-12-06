package com.fshake.mapboard.ui.map.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fshake.mapboard.R
import com.fshake.mapboard.ui.map.SelectionUi
import com.fshake.mapboard.ui.theme.MbSpacing

/**
 * 点中要素后的底部摘要卡。
 *
 * 现版用 Callout（SDK 自带气泡），Compose 下没有对应控件；
 * 换成底部卡片的好处是能放更多字段，也不遮住点中的位置。
 */
@Composable
fun SelectionCard(
    selection: SelectionUi,
    onOpenAttributes: () -> Unit,
    onEditGeometry: () -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .padding(MbSpacing.md)
            .widthIn(max = 420.dp)
            .fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        shadowElevation = 4.dp,
    ) {
        Column(modifier = Modifier.padding(MbSpacing.lg)) {
            Text(
                text = selection.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            selection.details.forEach { (label, value) ->
                Row(
                    modifier = Modifier.padding(top = MbSpacing.xs),
                    horizontalArrangement = Arrangement.spacedBy(MbSpacing.sm),
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = value,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(
                modifier = Modifier.padding(top = MbSpacing.sm),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onClose) {
                    Text(stringResource(R.string.action_close))
                }
                TextButton(onClick = onOpenAttributes) {
                    Text(stringResource(R.string.edit_action_attributes))
                }
                TextButton(onClick = onEditGeometry) {
                    Text(stringResource(R.string.action_edit))
                }
                // 删除不需要确认（2026-12-06 裁决 Q4=C）：误删靠随后的 Snackbar 撤销兜底
                TextButton(onClick = onDelete) {
                    Text(
                        text = stringResource(R.string.files_action_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}
