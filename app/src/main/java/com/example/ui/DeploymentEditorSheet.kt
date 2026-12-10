package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.DeploymentDateUtils
import com.example.data.DeploymentDraft
import com.example.data.DeploymentEntry

private val DEFAULT_SHIFT_PRESETS = listOf("Morning", "General", "Evening", "Night")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DeploymentEditorSheet(
    initialEntry: DeploymentEntry?,
    defaultDate: String,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSave: (DeploymentDraft) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var date by remember(initialEntry, defaultDate) { mutableStateOf(initialEntry?.date ?: defaultDate) }
    var name by remember(initialEntry) { mutableStateOf(initialEntry?.name ?: "") }
    var duty by remember(initialEntry) { mutableStateOf(initialEntry?.duty ?: "") }
    var location by remember(initialEntry) { mutableStateOf(initialEntry?.location ?: "") }
    var shift by remember(initialEntry) { mutableStateOf(initialEntry?.shift ?: "Morning") }
    var notes by remember(initialEntry) { mutableStateOf(initialEntry?.notes ?: "") }
    var validationError by remember { mutableStateOf<String?>(null) }
    var showDatePicker by remember { mutableStateOf(false) }

    if (showDatePicker) {
        val initialMillis = remember(date) { DeploymentDateUtils.parseIsoToUtcMillis(date) }
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let {
                            date = DeploymentDateUtils.formatMillisToIsoUtc(it)
                        }
                        showDatePicker = false
                    }
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!isSaving) onDismiss() },
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (initialEntry == null) {
                    stringResource(R.string.editor_new_title)
                } else {
                    stringResource(R.string.editor_edit_title)
                },
                style = MaterialTheme.typography.headlineSmall
            )

            OutlinedTextField(
                value = date,
                onValueChange = {
                    date = it
                    validationError = null
                },
                label = { Text(stringResource(R.string.field_date)) },
                singleLine = true,
                trailingIcon = {
                    IconButton(onClick = { showDatePicker = true }) {
                        Icon(
                            imageVector = Icons.Filled.CalendarMonth,
                            contentDescription = stringResource(R.string.pick_date)
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("editor_date_input")
            )

            OutlinedTextField(
                value = name,
                onValueChange = {
                    name = it.take(100)
                    validationError = null
                },
                label = { Text(stringResource(R.string.field_name)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("editor_name_input")
            )

            OutlinedTextField(
                value = duty,
                onValueChange = {
                    duty = it.take(120)
                    validationError = null
                },
                label = { Text(stringResource(R.string.field_duty)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("editor_duty_input")
            )

            OutlinedTextField(
                value = location,
                onValueChange = {
                    location = it.take(120)
                    validationError = null
                },
                label = { Text(stringResource(R.string.field_location)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("editor_location_input")
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.field_shift),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DEFAULT_SHIFT_PRESETS.forEach { preset ->
                        FilterChip(
                            selected = shift.equals(preset, ignoreCase = true),
                            onClick = {
                                shift = preset
                                validationError = null
                            },
                            label = { Text(preset) }
                        )
                    }
                }
                OutlinedTextField(
                    value = shift,
                    onValueChange = {
                        shift = it.take(60)
                        validationError = null
                    },
                    label = { Text(stringResource(R.string.field_shift)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("editor_shift_input")
                )
            }

            OutlinedTextField(
                value = notes,
                onValueChange = {
                    notes = it.take(300)
                    validationError = null
                },
                label = { Text(stringResource(R.string.field_notes)) },
                minLines = 2,
                maxLines = 3,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("editor_notes_input")
            )

            if (validationError != null) {
                Text(
                    text = validationError.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    enabled = !isSaving,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("editor_cancel_button")
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
                Button(
                    onClick = {
                        val draft = DeploymentDraft(
                            date = date,
                            name = name,
                            duty = duty,
                            location = location,
                            shift = shift,
                            notes = notes
                        )
                        val err = draft.validationError()
                        if (err != null) {
                            validationError = err
                        } else {
                            onSave(draft)
                        }
                    },
                    enabled = !isSaving,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("editor_save_button")
                ) {
                    if (isSaving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(
                        text = if (initialEntry == null) {
                            stringResource(R.string.action_save)
                        } else {
                            stringResource(R.string.action_update)
                        }
                    )
                }
            }
        }
    }
}
