package com.fshake.mapboard.ui.attribute

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import com.fshake.mapboard.ui.components.MapBoardSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.fshake.mapboard.R
import com.fshake.mapboard.domain.model.AttributeField
import com.fshake.mapboard.domain.model.AttributeFieldType
import com.fshake.mapboard.domain.query.FeatureQuery
import com.fshake.mapboard.domain.query.QueryCondition
import com.fshake.mapboard.domain.query.QueryConnector
import com.fshake.mapboard.domain.query.QueryOperator
import com.fshake.mapboard.ui.theme.MbSpacing

/**
 * 属性筛选抽屉。
 *
 * 只用“字段 + 运算符 + 值”这一种形态：图上框选是另一批的事（A6 计划 Q2=A），
 * 但条件本身可以叠最多 [FeatureQuery.MAX_CONDITIONS] 条，用与/或连接。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuerySheet(
    fields: List<AttributeField>,
    initial: FeatureQuery,
    error: String?,
    onApply: (FeatureQuery) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    // 只列能可靠筛选的字段：数值与文本（日期/布尔暂时不进筛选，见 operatorsFor 的说明）
    val supportedFields = fields.filter { it.type in SUPPORTED_TYPES }
    val drafts = remember(initial) {
        initial.conditions.ifEmpty {
            listOf(
                QueryCondition(
                    supportedFields.firstOrNull()?.name.orEmpty(),
                    defaultOperator(supportedFields.firstOrNull()),
                    "",
                ),
            )
        }.toMutableStateList()
    }
    var connector by remember(initial) { mutableStateOf(initial.connector) }

    MapBoardSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = MbSpacing.page)
                .padding(bottom = MbSpacing.lg),
        ) {
            Text(
                text = stringResource(R.string.attr_filter),
                style = MaterialTheme.typography.titleMedium,
            )
            if (drafts.size > 1) {
                Row(
                    modifier = Modifier.padding(top = MbSpacing.sm),
                    horizontalArrangement = Arrangement.spacedBy(MbSpacing.xs),
                ) {
                    QueryConnector.entries.forEach { option ->
                        FilterChip(
                            selected = connector == option,
                            onClick = { connector = option },
                            label = {
                                Text(
                                    if (option == QueryConnector.AND) {
                                        stringResource(R.string.attr_filter_and)
                                    } else {
                                        stringResource(R.string.attr_filter_or)
                                    },
                                )
                            },
                        )
                    }
                }
            }
            drafts.forEachIndexed { index, condition ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = MbSpacing.sm),
                    horizontalArrangement = Arrangement.spacedBy(MbSpacing.xs),
                ) {
                    DropdownButton(
                        text = fields.firstOrNull { it.name == condition.field }?.displayName
                            ?: stringResource(R.string.attr_filter_field),
                        modifier = Modifier.weight(1.2f),
                    ) { dismiss ->
                        supportedFields.forEach { field ->
                            DropdownMenuItem(
                                text = { Text(field.displayName) },
                                onClick = {
                                    dismiss()
                                    drafts[index] = condition.copy(
                                        field = field.name,
                                        op = defaultOperator(field),
                                    )
                                },
                            )
                        }
                    }
                    DropdownButton(
                        text = operatorLabel(condition.op),
                        modifier = Modifier.weight(1f),
                    ) { dismiss ->
                        val field = supportedFields.firstOrNull { it.name == condition.field }
                        operatorsFor(field).forEach { option ->
                            DropdownMenuItem(
                                text = { Text(operatorLabel(option)) },
                                onClick = {
                                    dismiss()
                                    drafts[index] = condition.copy(op = option)
                                },
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = condition.value,
                    onValueChange = { drafts[index] = condition.copy(value = it) },
                    singleLine = true,
                    label = { Text(stringResource(R.string.attr_filter_value)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = MbSpacing.xs),
                )
                if (drafts.size > 1) {
                    TextButton(
                        onClick = { drafts.removeAt(index) },
                        modifier = Modifier.padding(top = MbSpacing.xs),
                    ) {
                        Text(stringResource(R.string.attr_filter_remove))
                    }
                }
            }
            if (supportedFields.isEmpty()) {
                Text(
                    text = stringResource(R.string.attr_filter_no_field),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = MbSpacing.sm),
                )
            }
            if (drafts.size < FeatureQuery.MAX_CONDITIONS && supportedFields.isNotEmpty()) {
                TextButton(
                    onClick = {
                        val field = supportedFields.firstOrNull()
                        drafts += QueryCondition(field?.name.orEmpty(), defaultOperator(field), "")
                    },
                    modifier = Modifier.padding(top = MbSpacing.sm),
                ) {
                    Text(stringResource(R.string.attr_filter_add))
                }
            }
            if (error != null) {
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = MbSpacing.sm),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = MbSpacing.md),
                horizontalArrangement = Arrangement.spacedBy(MbSpacing.sm),
            ) {
                TextButton(onClick = onClear) { Text(stringResource(R.string.attr_filter_clear)) }
                Button(
                    onClick = { onApply(FeatureQuery(drafts.toList(), connector)) },
                    enabled = supportedFields.isNotEmpty() && drafts.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.attr_filter_apply))
                }
            }
        }
    }
}

@Composable
private fun DropdownButton(
    text: String,
    modifier: Modifier = Modifier,
    items: @Composable (dismiss: () -> Unit) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Text(text = text, maxLines = 1)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            items { expanded = false }
        }
    }
}

/** 数值字段给大小比较，文本字段给包含/开头，日期等其余类型只给等值与区间。 */
private fun operatorsFor(field: AttributeField?): List<QueryOperator> = when (field?.type) {
    AttributeFieldType.INTEGER, AttributeFieldType.FLOAT, AttributeFieldType.OBJECT_ID ->
        listOf(
            QueryOperator.GREATER,
            QueryOperator.LESS,
            QueryOperator.GREATER_OR_EQUAL,
            QueryOperator.LESS_OR_EQUAL,
            QueryOperator.EQUALS,
            QueryOperator.NOT_EQUALS,
        )

    AttributeFieldType.TEXT, AttributeFieldType.GUID, null ->
        listOf(
            QueryOperator.CONTAINS,
            QueryOperator.STARTS_WITH,
            QueryOperator.EQUALS,
            QueryOperator.NOT_EQUALS,
        )

    // 日期/布尔/其它类型不给运算符：库里的表示（true/false、时间戳毫秒或 DATE 字面量）
    // 与界面显示的文本（是/否、yyyy-MM-dd HH:mm:ss）对不上，硬拼出来的 where 只会得到 0 条。
    // 这些类型的字段在下拉里就过滤掉（见 supportedFields），不做“看起来能筛其实筛不出”的入口。
    else -> emptyList()
}

private fun defaultOperator(field: AttributeField?): QueryOperator = operatorsFor(field).first()

@Composable
private fun operatorLabel(operator: QueryOperator): String = stringResource(
    when (operator) {
        QueryOperator.EQUALS -> R.string.attr_op_equals
        QueryOperator.NOT_EQUALS -> R.string.attr_op_not_equals
        QueryOperator.GREATER -> R.string.attr_op_greater
        QueryOperator.LESS -> R.string.attr_op_less
        QueryOperator.GREATER_OR_EQUAL -> R.string.attr_op_greater_equal
        QueryOperator.LESS_OR_EQUAL -> R.string.attr_op_less_equal
        QueryOperator.CONTAINS -> R.string.attr_op_contains
        QueryOperator.STARTS_WITH -> R.string.attr_op_starts_with
    },
)
/** 能可靠筛选的字段类型：数值走大小比较，文本/GUID 走包含与开头。 */
private val SUPPORTED_TYPES = setOf(
    AttributeFieldType.INTEGER,
    AttributeFieldType.FLOAT,
    AttributeFieldType.OBJECT_ID,
    AttributeFieldType.TEXT,
    AttributeFieldType.GUID,
)

