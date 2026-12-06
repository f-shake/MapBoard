package com.fshake.mapboard.ui.edit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Redo
import androidx.compose.material.icons.outlined.Subject
import androidx.compose.material.icons.outlined.Undo
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.fshake.mapboard.R
import com.fshake.mapboard.domain.model.EditMode
import com.fshake.mapboard.domain.model.EditingState
import com.fshake.mapboard.ui.components.MbFloatSurface
import com.fshake.mapboard.ui.components.MbIcon
import com.fshake.mapboard.ui.theme.MbSpacing

/**
 * 顶部编辑条：绘制/编辑时唯一的操作入口。
 *
 * 放顶部是因为编辑时屏幕中央与底部都要留给地图（顶点要看得见、手指要够得着），
 * 与现版 MAUI 的 `EditBar` 同一位置。按钮按“改动类→提交类”从左到右排：
 * 撤销、重做、删除选中、新增部分、属性，右边是取消与保存。
 */
@Composable
fun EditBar(
    editing: EditingState,
    sessionCanUndo: Boolean,
    sessionCanRedo: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onDeleteElement: () -> Unit,
    onAddPart: () -> Unit,
    onAttributes: () -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = when (editing.mode) {
        EditMode.CREATING -> stringResource(R.string.edit_title_creating)
        EditMode.EDITING -> stringResource(R.string.edit_title_editing)
        EditMode.NONE -> ""
    }
    val layer = editing.layerName.orEmpty()

    MbFloatSurface(modifier = modifier.fillMaxWidth()) {
        Text(
            text = if (layer.isEmpty()) title else "$title · $layer",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = MbSpacing.xs),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            EditAction(
                icon = Icons.Outlined.Undo,
                description = stringResource(R.string.edit_action_undo),
                enabled = sessionCanUndo,
                onClick = onUndo,
            )
            EditAction(
                icon = Icons.Outlined.Redo,
                description = stringResource(R.string.edit_action_redo),
                enabled = sessionCanRedo,
                onClick = onRedo,
            )
            EditAction(
                icon = Icons.Outlined.DeleteOutline,
                description = stringResource(R.string.edit_action_delete_element),
                enabled = editing.canDeleteSelection,
                onClick = onDeleteElement,
            )
            EditAction(
                icon = Icons.Outlined.Add,
                description = stringResource(R.string.edit_action_add_part),
                enabled = editing.canAddPart,
                onClick = onAddPart,
            )
            EditAction(
                icon = Icons.Outlined.Subject,
                description = stringResource(R.string.edit_action_attributes),
                onClick = onAttributes,
            )
            Spacer(modifier = Modifier.weight(1f))
            TextButton(
                onClick = onCancel,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text(stringResource(R.string.edit_action_cancel))
            }
            TextButton(
                onClick = onSave,
                enabled = canSubmitEditing(editing),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text(
                    text = stringResource(R.string.edit_action_save),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun EditAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        // 36dp 而不是默认 48dp：五个动作加两个文字按钮在 360dp 宽的手机上要放得下
        modifier = Modifier.size(36.dp),
    ) {
        MbIcon(
            imageVector = icon,
            contentDescription = description,
            tint = if (enabled) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
            },
        )
    }
}

/**
 * 编辑条上的“保存”按钮要不要亮。
 *
 * 单独抽出来是因为它同时受两类条件约束：会话得在跑、几何得有个起步（点已落、线至少两点），
 * 后者允许“先点保存被拦一下、再接着画”，不必把按钮做成时隐时现。
 */
fun canSubmitEditing(editing: EditingState): Boolean = editing.active && editing.vertexCount > 0
