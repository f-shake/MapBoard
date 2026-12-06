package com.fshake.mapboard.ui.edit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.fshake.mapboard.R
import com.fshake.mapboard.domain.attribute.AttributeDraft
import com.fshake.mapboard.domain.attribute.AttributeText
import com.fshake.mapboard.domain.attribute.AttributeValue
import com.fshake.mapboard.domain.model.AttributeFieldType
import com.fshake.mapboard.ui.UiText
import com.fshake.mapboard.ui.map.AttributeEditorUi
import com.fshake.mapboard.ui.resolve
import com.fshake.mapboard.ui.theme.MbSpacing
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

/**
 * 属性编辑抽屉。
 *
 * 用抽屉而不是新页面：移动端改两个字段不该跳走再回来，抽屉里还能看见地图。
 * 日期用系统日期选择器（不让用户手打格式），日期时间是“先日期再时间”两步；
 * 出错只标红并在行下给一句，**不清空用户输入**。
 *
 * 提示必须由抽屉自己的 `SnackbarHost` 显示：抽屉是独立 Dialog 窗口，主界面的提示会被它整条盖住
 * （“保存失败”这种最该看到的话正好看不到）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttributeEditorSheet(
    editor: AttributeEditorUi,
    message: UiText?,
    messageToken: Long,
    onUpdate: (Int, String) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
    onMessageShown: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val snackbar = remember { SnackbarHostState() }
    var dateIndex by remember { mutableStateOf(-1) }
    var timeIndex by remember { mutableStateOf(-1) }
    var pendingDate by remember { mutableStateOf<LocalDate?>(null) }

    val messageText = message?.resolve()
    LaunchedEffect(messageToken) {
        messageText?.let {
            snackbar.showSnackbar(it)
            onMessageShown()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = MbSpacing.page, vertical = MbSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.attr_editor_title),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (editor.title.isNotEmpty()) {
                            Text(
                                text = editor.title,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Text(
                        text = stringResource(
                            R.string.attr_editor_counter,
                            editor.drafts.size,
                            editor.drafts.count { it.editable },
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider()
                LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                    itemsIndexed(editor.drafts, key = { _, draft -> draft.name }) { index, draft ->
                        AttributeRow(
                            draft = draft,
                            onTextChange = { text -> onUpdate(index, text) },
                            onPickDate = { dateIndex = index },
                            onClear = { onUpdate(index, "") },
                        )
                    }
                }
                HorizontalDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = MbSpacing.page, vertical = MbSpacing.sm),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.edit_action_cancel))
                    }
                    TextButton(onClick = onSave, enabled = !editor.saving) {
                        Text(stringResource(R.string.attr_editor_save))
                    }
                }
            }
            SnackbarHost(
                hostState = snackbar,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 56.dp),
            )
        }
    }

    // 日期选择：DATE 一步完成；DATE_TIME 还需要接着选时间
    if (dateIndex >= 0) {
        val draft = editor.drafts.getOrNull(dateIndex)
        // 日期时间字段的初值要取它自己的日期，不是“今天”：否则改个年份会先跳回今天
        val current = draft?.value()
        val initial = when (current) {
            is AttributeValue.Date -> current.value
            is AttributeValue.DateTime -> current.value.toLocalDate()
            else -> LocalDate.now()
        }
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { dateIndex = -1 },
            confirmButton = {
                TextButton(
                    onClick = {
                        val millis = pickerState.selectedDateMillis
                        val picked = millis?.let {
                            Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
                        } ?: initial
                        if (draft != null) {
                            if (draft.type == AttributeFieldType.DATE) {
                                onUpdate(dateIndex, AttributeText.format(AttributeValue.Date(picked)))
                            } else {
                                pendingDate = picked
                                timeIndex = dateIndex
                            }
                        } else {
                            dateIndex = -1
                        }
                    },
                ) {
                    Text(stringResource(R.string.action_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { dateIndex = -1 }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        ) {
            DatePicker(state = pickerState)
        }
    }

    // 时间选择：DATE_TIME 的第二步
    val dateForTime = pendingDate
    if (timeIndex >= 0 && dateForTime != null) {
        val draft = editor.drafts.getOrNull(timeIndex)
        // 已有时间要继承它的时分秒（只改了日期时不该把时间清零）
        val existing = (draft?.value() as? AttributeValue.DateTime)?.value
        val timeState = rememberTimePickerState(
            initialHour = existing?.hour ?: 0,
            initialMinute = existing?.minute ?: 0,
            is24Hour = true,
        )
        AlertDialog(
            onDismissRequest = {
                timeIndex = -1
                pendingDate = null
            },
            text = { TimePicker(state = timeState) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val dateTime: LocalDateTime = dateForTime.atTime(
                            timeState.hour,
                            timeState.minute,
                            existing?.second ?: 0,
                        )
                        onUpdate(timeIndex, AttributeText.format(AttributeValue.DateTime(dateTime)))
                        timeIndex = -1
                        pendingDate = null
                    },
                ) {
                    Text(stringResource(R.string.action_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        timeIndex = -1
                        pendingDate = null
                    },
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun AttributeRow(
    draft: AttributeDraft,
    onTextChange: (String) -> Unit,
    onPickDate: () -> Unit,
    onClear: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MbSpacing.page, vertical = MbSpacing.xs),
    ) {
        when {
            !draft.editable -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = draft.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = draft.text.ifEmpty { "—" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                draft.hint?.let { hint ->
                    Text(
                        text = hint,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            draft.type == AttributeFieldType.DATE || draft.type == AttributeFieldType.DATE_TIME -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = draft.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = draft.text.ifEmpty { "—" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (draft.error != null) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                    TextButton(onClick = onClear) {
                        Text(stringResource(R.string.attr_editor_clear_date))
                    }
                    TextButton(onClick = onPickDate) {
                        Text(stringResource(R.string.attr_editor_pick_date))
                    }
                }
                draft.error?.let { error ->
                    Text(
                        text = error,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            else -> {
                OutlinedTextField(
                    value = draft.text,
                    onValueChange = onTextChange,
                    label = { Text(draft.displayName) },
                    singleLine = true,
                    isError = draft.error != null,
                    supportingText = draft.error?.let { error -> { Text(error) } },
                    keyboardOptions = when (draft.type) {
                        AttributeFieldType.INTEGER ->
                            KeyboardOptions(keyboardType = KeyboardType.Number)

                        AttributeFieldType.FLOAT ->
                            KeyboardOptions(keyboardType = KeyboardType.Decimal)

                        else -> KeyboardOptions.Default
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
