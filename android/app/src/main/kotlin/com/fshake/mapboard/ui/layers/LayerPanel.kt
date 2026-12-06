package com.fshake.mapboard.ui.layers

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.fshake.mapboard.domain.model.GroupVisibility
import com.fshake.mapboard.domain.model.LayerAvailability
import com.fshake.mapboard.domain.model.LayerEntry
import com.fshake.mapboard.domain.model.LayerGroup
import com.fshake.mapboard.domain.model.LayerGroups
import com.fshake.mapboard.domain.model.LayerId
import com.fshake.mapboard.R
import com.fshake.mapboard.ui.map.MapUiState
import com.fshake.mapboard.ui.theme.MbSpacing
import kotlin.math.roundToInt



/**
 * 图层面板：层序/分组两种视图、组头三态、单层开关、行菜单。
 *
 * 行菜单照现版 4 项，但本环节只有“属性表”可用；其余三项置灰并提示“后续版本提供”
 * （用户 2026-12-05 裁决）。**没有任何增删改图层的能力**，删除项也绝不落到真实删除。
 */
@Composable
fun LayerPanel(
    state: MapUiState,
    onToggleLayer: (LayerId, Boolean) -> Unit,
    onToggleGroup: (String) -> Unit,
    onToggleExpanded: (String) -> Unit,
    onSetGrouped: (Boolean) -> Unit,
    onMove: (Int, Int) -> Unit,
    onMoveGroup: (LayerEntry, String?) -> Unit,
    onSetColor: (LayerEntry, Int) -> Unit,
    onSetLabels: (LayerEntry, Boolean, String?, Double?) -> Unit,
    onOpenAttributes: (LayerEntry) -> Unit,
    onNotImplemented: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuLayerId by remember { mutableStateOf<String?>(null) }
    var movingLayer by remember { mutableStateOf<LayerEntry?>(null) }
    // 存 id 而不是 LayerEntry：抽屉开着时改了颜色/标注，状态会刷新，存快照会一直显示旧值
    var stylingLayerId by remember { mutableStateOf<String?>(null) }
    Column(modifier = modifier.padding(horizontal = MbSpacing.page)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = MbSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.layers_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            FilterChip(
                selected = !state.grouped,
                onClick = { onSetGrouped(false) },
                label = { Text(stringResource(R.string.layers_mode_list)) },
                modifier = Modifier.padding(end = MbSpacing.sm),
            )
            FilterChip(
                selected = state.grouped,
                onClick = { onSetGrouped(true) },
                label = { Text(stringResource(R.string.layers_mode_group)) },
            )
        }

        if (state.layers.isEmpty()) {
            Text(
                text = stringResource(R.string.layers_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = MbSpacing.section),
            )
            return@Column
        }

        if (state.grouped) {
            LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                state.groups.forEach { group ->
                    item(key = "g-${group.name}") {
                        GroupHeader(
                            group = group,
                            onToggle = { onToggleGroup(group.name) },
                            onToggleExpanded = { onToggleExpanded(group.name) },
                        )
                    }
                    if (group.expanded) {
                        items(group.layers, key = { it.id.value }) { layer ->
                            LayerRow(
                                layer = layer,
                                menuOpen = menuLayerId == layer.id.value,
                                onToggle = { onToggleLayer(layer.id, it) },
                                onMenu = { menuLayerId = layer.id.value },
                        onMoveGroup = { movingLayer = layer },
                        onOpenStyle = { stylingLayerId = layer.id.value },
                                onDismissMenu = { menuLayerId = null },
                                onOpenAttributes = { onOpenAttributes(layer) },
                                onNotImplemented = onNotImplemented,
                            )
                        }
                    }
                }
            }
        } else {
            // 按顺序模式支持长按拖动重排（A6 的 S3）：拖动只改本地偏移，松手才提交一次
            val density = LocalDensity.current
            val rowHeightPx = with(density) { LAYER_ROW_HEIGHT.toPx() }
            var draggingIndex by remember { mutableStateOf<Int?>(null) }
            var dragDelta by remember { mutableFloatStateOf(0f) }
            LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                itemsIndexed(state.layers, key = { _, layer -> layer.id.value }) { index, layer ->
                    val dragging = draggingIndex == index
                    LayerRow(
                        layer = layer,
                        menuOpen = menuLayerId == layer.id.value,
                        onToggle = { onToggleLayer(layer.id, it) },
                        onMenu = { menuLayerId = layer.id.value },
                        onMoveGroup = { movingLayer = layer },
                        onOpenStyle = { stylingLayerId = layer.id.value },
                        onDismissMenu = { menuLayerId = null },
                        onOpenAttributes = { onOpenAttributes(layer) },
                        onNotImplemented = onNotImplemented,
                        modifier = Modifier
                            .zIndex(if (dragging) 1f else 0f)
                            .graphicsLayer { translationY = if (dragging) dragDelta else 0f }
                            .pointerInput(index, state.layers.size) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        draggingIndex = index
                                        dragDelta = 0f
                                    },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        dragDelta += amount.y
                                    },
                                    onDragCancel = {
                                        draggingIndex = null
                                        dragDelta = 0f
                                    },
                                    onDragEnd = {
                                        val from = draggingIndex
                                        val moved = (dragDelta / rowHeightPx).roundToInt()
                                        draggingIndex = null
                                        dragDelta = 0f
                                        if (from != null) {
                                            val to = (from + moved).coerceIn(0, state.layers.lastIndex)
                                            if (to != from) {
                                                onMove(from, to)
                                            }
                                        }
                                    },
                                )
                            },
                    )
                }
            }
        }
    }

    stylingLayerId?.let { id ->
        val layer = state.layers.firstOrNull { it.id.value == id }
        if (layer == null) {
            stylingLayerId = null
        } else {
            LayerStyleSheet(
                layer = layer,
                onColor = { argb -> onSetColor(layer, argb) },
                onLabels = { enabled, field, size -> onSetLabels(layer, enabled, field, size) },
                onDismiss = { stylingLayerId = null },
            )
        }
    }

    movingLayer?.let { layer ->
        GroupPickerDialog(
            layer = layer,
            groups = state.groups.map { it.name }.filter { it != LayerGroups.UNGROUPED },
            onPick = { group ->
                onMoveGroup(layer, group)
                movingLayer = null
            },
            onDismiss = { movingLayer = null },
        )
    }
}

/** 拖动重排用的一行高度：与 LayerRow 的内边距一起决定换位阈值。 */
private val LAYER_ROW_HEIGHT = 56.dp

@Composable
private fun groupVisibilityLabel(visibility: GroupVisibility): String = when (visibility) {
    GroupVisibility.AllVisible -> stringResource(R.string.layers_group_all_visible)
    GroupVisibility.AllHidden -> stringResource(R.string.layers_group_all_hidden)
    GroupVisibility.Mixed -> stringResource(R.string.layers_group_partial)
}

@Composable
private fun GroupHeader(
    group: LayerGroup,
    onToggle: () -> Unit,
    onToggleExpanded: () -> Unit,
) {
    val visibilityLabel = groupVisibilityLabel(group.visibility)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = MbSpacing.md, bottom = MbSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = group.name,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.weight(1f),
        )
        // 三态勾选框代替原来的“全部可见/部分可见/全部隐藏”三个文字按钮（用户 2026-12-06 要求）：
        // 半选就是“部分可见”，比一句话更直观，也省掉两行字宽
        TriStateCheckbox(
            state = when (group.visibility) {
                GroupVisibility.AllVisible -> ToggleableState.On
                GroupVisibility.AllHidden -> ToggleableState.Off
                GroupVisibility.Mixed -> ToggleableState.Indeterminate
            },
            onClick = onToggle,
            modifier = Modifier.semantics {
                contentDescription = visibilityLabel
            },
        )
        TextButton(onClick = onToggleExpanded) {
            Text(
                text = if (group.expanded) {
                    stringResource(R.string.layers_group_collapse)
                } else {
                    stringResource(R.string.layers_group_expand)
                },
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

@Composable
private fun LayerRow(
    layer: LayerEntry,
    menuOpen: Boolean,
    onToggle: (Boolean) -> Unit,
    onMenu: () -> Unit,
    onDismissMenu: () -> Unit,
    onOpenAttributes: () -> Unit,
    onNotImplemented: () -> Unit,
    onMoveGroup: () -> Unit,
    onOpenStyle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onMenu)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = layer.displayName,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(end = MbSpacing.sm),
        )
        Text(
            text = when (layer.availability) {
                LayerAvailability.Available -> ""
                LayerAvailability.MissingTable -> stringResource(R.string.layers_unavailable_table)
                is LayerAvailability.LoadFailed -> stringResource(R.string.layers_unavailable_failed)
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error,
        )
        Switch(checked = layer.visible, onCheckedChange = onToggle)
        DropdownMenu(expanded = menuOpen, onDismissRequest = onDismissMenu) {
            LaterMenuItem(
                text = stringResource(R.string.layers_menu_query),
                onClick = {
                    onDismissMenu()
                    onNotImplemented()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.layers_menu_attributes)) },
                onClick = {
                    onDismissMenu()
                    onOpenAttributes()
                },
            )
            // 拖拽不稳时的兜底入口（A6 计划 Q26=A）：跨组移动也能从这里走
            DropdownMenuItem(
                text = { Text(stringResource(R.string.layers_menu_move_group)) },
                onClick = {
                    onDismissMenu()
                    onMoveGroup()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.layers_menu_style)) },
                onClick = {
                    onDismissMenu()
                    onOpenStyle()
                },
            )
            LaterMenuItem(
                text = stringResource(R.string.layers_menu_delete),
                onClick = {
                    onDismissMenu()
                    onNotImplemented()
                },
            )
        }
    }
}

/**
 * “后续版本提供”的菜单项：文字弱化，但**仍然可点**。
 *
 * Material3 的 `DropdownMenuItem(enabled = false)` 会连 `onClick` 一起禁掉，
 * 那样用户点灰项什么反应都没有——“置灰并提示后续版本提供”里的提示就永远出不来。
 */
@Composable
private fun LaterMenuItem(text: String, onClick: () -> Unit) {
    DropdownMenuItem(
        text = {
            Text(
                text = text,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            )
        },
        onClick = onClick,
    )
}










/**
 * 把图层换到另一个分组。
 *
 * 拖拽跨组在手机上不好瞄准，所以留了这个菜单入口（A6 计划 Q26=A）：列出已有分组、可新建、
 * 也可以移出分组（写回 layers.json 时是 `Group: null`）。
 */
@Composable
private fun GroupPickerDialog(
    layer: LayerEntry,
    groups: List<String>,
    onPick: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var newGroup by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.layers_menu_move_group)) },
        text = {
            Column {
                Text(text = layer.displayName, style = MaterialTheme.typography.bodyMedium)
                groups.forEach { name ->
                    TextButton(onClick = { onPick(name) }, modifier = Modifier.fillMaxWidth()) {
                        Text(name, modifier = Modifier.fillMaxWidth())
                    }
                }
                TextButton(onClick = { onPick(null) }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.layers_move_out_group), modifier = Modifier.fillMaxWidth())
                }
                OutlinedTextField(
                    value = newGroup,
                    onValueChange = { newGroup = it },
                    label = { Text(stringResource(R.string.layers_new_group)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onPick(newGroup.trim()) },
                enabled = newGroup.isNotBlank(),
            ) {
                Text(stringResource(R.string.action_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}








