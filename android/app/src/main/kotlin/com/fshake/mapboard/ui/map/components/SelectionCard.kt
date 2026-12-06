package com.fshake.mapboard.ui.map.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fshake.mapboard.R
import com.fshake.mapboard.ui.map.SelectionUi
import com.fshake.mapboard.ui.theme.MbSpacing

/**
 * 点中要素后的底部摘要卡。
 *
 * 现版用 Callout（SDK 自带气泡），Compose 下没有对应控件；换成底部卡片能放更多字段，
 * 也不遮住点中的位置。
 *
 * 属性区固定三行高、内部可上下拖动（用户 2026-12-06 的要求）：字段不再被截断成三条，
 * 但卡片高度不跟着字段数量长——野外单手拿着手机时，一张会自己变高的卡片最碍事。
 * 名称列定宽右对齐、值列左对齐，两列不靠文字长短自然对齐。
 */
@Composable
fun SelectionCard(
    selection: SelectionUi,
    onOpenAttributes: () -> Unit,
    onEditGeometry: () -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    /**
     * 「属性表」入口：打开该图层的属性表抽屉。
     *
     * 传 null 表示不显示（没有工程、图层已不在时）。属性表是抽屉而不是独立页面，
     * 所以点它回到的是**上次那份筛选与页码**——从属性表定位出来之后要能原路回去。
     */
    onOpenAttributeTable: (() -> Unit)? = null,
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
            if (selection.details.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .padding(top = MbSpacing.sm)
                        .heightIn(max = DETAIL_WINDOW_HEIGHT)
                        .verticalScroll(rememberScrollState()),
                ) {
                    selection.details.forEachIndexed { index, (label, value) ->
                        if (index > 0) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                            )
                        }
                        Row(modifier = Modifier.padding(vertical = MbSpacing.xs)) {
                            Text(
                                text = label,
                                modifier = Modifier.width(LABEL_WIDTH),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.End,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = value,
                                modifier = Modifier
                                    .padding(start = MbSpacing.sm)
                                    .weight(1f),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.padding(top = MbSpacing.sm),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onClose) {
                    Text(stringResource(R.string.action_close))
                }
                onOpenAttributeTable?.let { open ->
                    TextButton(onClick = open) {
                        Text(stringResource(R.string.attr_open))
                    }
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

/** 名称列宽：够放四个汉字加省略号，再宽就把值列挤没了。 */
private val LABEL_WIDTH = 88.dp

/** 三行窗口：两行 + 一个半行，滚动与否一眼能看出来。 */
private val DETAIL_WINDOW_HEIGHT = 68.dp
