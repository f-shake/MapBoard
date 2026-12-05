package com.fshake.mapboard.ui.layers

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fshake.mapboard.R
import com.fshake.mapboard.domain.model.GroupVisibility
import com.fshake.mapboard.domain.model.LayerAvailability
import com.fshake.mapboard.domain.model.LayerEntry
import com.fshake.mapboard.domain.model.LayerGroup
import com.fshake.mapboard.domain.model.LayerId
import com.fshake.mapboard.ui.map.MapUiState
import com.fshake.mapboard.ui.theme.MbSpacing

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
    onOpenAttributes: (LayerEntry) -> Unit,
    onNotImplemented: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuLayerId by remember { mutableStateOf<String?>(null) }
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
                                onDismissMenu = { menuLayerId = null },
                                onOpenAttributes = { onOpenAttributes(layer) },
                                onNotImplemented = onNotImplemented,
                            )
                        }
                    }
                }
            }
        } else {
            LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                items(state.layers, key = { it.id.value }) { layer ->
                    LayerRow(
                        layer = layer,
                        menuOpen = menuLayerId == layer.id.value,
                        onToggle = { onToggleLayer(layer.id, it) },
                        onMenu = { menuLayerId = layer.id.value },
                        onDismissMenu = { menuLayerId = null },
                        onOpenAttributes = { onOpenAttributes(layer) },
                        onNotImplemented = onNotImplemented,
                    )
                }
            }
        }
    }
}

@Composable
private fun GroupHeader(
    group: LayerGroup,
    onToggle: () -> Unit,
    onToggleExpanded: () -> Unit,
) {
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
        TextButton(onClick = onToggle) {
            Text(
                text = when (group.visibility) {
                    GroupVisibility.AllVisible -> stringResource(R.string.layers_group_all_visible)
                    GroupVisibility.AllHidden -> stringResource(R.string.layers_group_all_hidden)
                    GroupVisibility.Mixed -> stringResource(R.string.layers_group_partial)
                },
                style = MaterialTheme.typography.labelMedium,
            )
        }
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
) {
    Row(
        modifier = Modifier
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
            LaterMenuItem(
                text = stringResource(R.string.layers_menu_style),
                onClick = {
                    onDismissMenu()
                    onNotImplemented()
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
