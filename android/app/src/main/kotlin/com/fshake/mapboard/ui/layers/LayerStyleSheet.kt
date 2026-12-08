package com.fshake.mapboard.ui.layers

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import com.fshake.mapboard.ui.components.MapBoardSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.fshake.mapboard.R
import com.fshake.mapboard.domain.model.LayerEntry
import com.fshake.mapboard.ui.theme.MbSpacing
import kotlin.math.roundToInt

/**
 * 图层样式抽屉：颜色与标注。
 *
 * 只做“桌面端也有的那几项”（颜色、标注开关/字段/字号），不做符号形状与分类色块编辑：
 * 分类着色要按每个唯一值列一遍，手机屏幕上那是一个长列表，收益远不如先把颜色改对。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LayerStyleSheet(
    layer: LayerEntry,
    onColor: (Int) -> Unit,
    onLabels: (enabled: Boolean, field: String?, fontSize: Double?) -> Unit,
    onDismiss: () -> Unit,
) {
    val firstLabel = layer.info.labels.firstOrNull()
    var labelsEnabled by remember(layer.id.value) { mutableStateOf(firstLabel != null) }
    // 桌面端的标注表达式可能是多行 Arcade 脚本：那种情况下这里没有“字段”可显示，
    // 只能按“未选字段”处理，否则按钮上会出现半截脚本（设备实测过）
    var labelField by remember(layer.id.value) {
        mutableStateOf(firstLabel?.expression?.let(::simpleFieldName))
    }
    var labelSize by remember(layer.id.value) { mutableStateOf((firstLabel?.fontSize ?: 10.0).toFloat()) }
    var fieldMenu by remember { mutableStateOf(false) }

    MapBoardSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MbSpacing.page)
                .padding(bottom = MbSpacing.lg),
        ) {
            Text(text = layer.displayName, style = MaterialTheme.typography.titleMedium)
            Text(
                text = stringResource(R.string.layers_style_color),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(top = MbSpacing.md),
            )
            Row(
                modifier = Modifier.padding(top = MbSpacing.sm),
                horizontalArrangement = Arrangement.spacedBy(MbSpacing.sm),
            ) {
                SWATCHES.forEach { argb ->
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .background(Color(argb), CircleShape)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                            .clickable { onColor(argb) },
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = MbSpacing.lg),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.layers_style_labels),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = labelsEnabled,
                    onCheckedChange = { enabled ->
                        labelsEnabled = enabled
                        onLabels(enabled, labelField, labelSize.toDouble())
                    },
                )
            }
            if (labelsEnabled) {
                Box {
                    OutlinedButton(
                        onClick = { fieldMenu = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = MbSpacing.sm),
                    ) {
                        Text(
                            text = labelField ?: stringResource(R.string.layers_style_label_field),
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                    }
                    DropdownMenu(expanded = fieldMenu, onDismissRequest = { fieldMenu = false }) {
                        layer.info.fields.forEach { field ->
                            val name = field.name ?: return@forEach
                            DropdownMenuItem(
                                text = { Text(field.displayName.ifBlank { name }) },
                                onClick = {
                                    fieldMenu = false
                                    labelField = name
                                    onLabels(true, name, labelSize.toDouble())
                                },
                            )
                        }
                    }
                }
                Text(
                    text = stringResource(R.string.layers_style_label_size, labelSize.roundToInt()),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = MbSpacing.md),
                )
                Slider(
                    value = labelSize,
                    onValueChange = { labelSize = it },
                    onValueChangeFinished = { onLabels(true, labelField, labelSize.toDouble()) },
                    valueRange = 8f..28f,
                    steps = 19,
                )
            }
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.End)
                    .padding(top = MbSpacing.sm),
            ) {
                Text(stringResource(R.string.action_close))
            }
        }
    }
}

/** 只认最简单的 $feature.字段 形式；多行脚本返回 null，界面按“未选字段”处理。 */
private fun simpleFieldName(expression: String): String? =
    Regex("^${'$'}feature\\.([A-Za-z0-9_\\u4e00-\\u9fa5]+)$")
        .find(expression.trim())
        ?.groupValues
        ?.get(1)

/** 常用野外配色：红黄绿蓝橙青紫灰。 */
private val SWATCHES = listOf(
    0xFFE53935.toInt(),
    0xFFFB8C00.toInt(),
    0xFF43A047.toInt(),
    0xFF1E88E5.toInt(),
    0xFF00ACC1.toInt(),
    0xFF8E24AA.toInt(),
    0xFF6D4C41.toInt(),
    0xFF546E7A.toInt(),
)

