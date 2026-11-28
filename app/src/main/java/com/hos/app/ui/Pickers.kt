package com.hos.app.ui

import com.hos.app.core.i18n.tr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.hos.app.ui.theme.DialogShape
import com.hos.app.ui.theme.HosTheme

private const val DAY_MS = 86_400_000L

/** Material date picker speaking epoch days (its own millis are UTC midnight). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayPickerDialog(initialDay: Long, onPick: (Long) -> Unit, onDismiss: () -> Unit) {
    val state = rememberDatePickerState(initialSelectedDateMillis = initialDay * DAY_MS)
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { state.selectedDateMillis?.let { onPick(Math.floorDiv(it, DAY_MS)) }; onDismiss() }) {
                Text(tr("OK"), color = HosTheme.colors.sage)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel"), color = HosTheme.colors.dim) } },
    ) { DatePicker(state = state) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MinutePickerDialog(initialMinute: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    val state = rememberTimePickerState(initialHour = initialMinute / 60, initialMinute = initialMinute % 60)
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = DialogShape,
        containerColor = HosTheme.colors.card,
        confirmButton = {
            TextButton(onClick = { onPick(state.hour * 60 + state.minute); onDismiss() }) { Text(tr("OK"), color = HosTheme.colors.sage) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel"), color = HosTheme.colors.dim) } },
        text = { TimePicker(state = state) },
    )
}

/** Generic confirm dialog in the app's dialog shape. */
@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val c = HosTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = DialogShape,
        containerColor = c.card,
        title = { Text(title, color = c.text) },
        text = { Text(text, color = c.dim) },
        confirmButton = { TextButton(onClick = { onConfirm(); onDismiss() }) { Text(confirm, color = c.terra) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Cancel"), color = c.dim) } },
    )
}

/** Simple single-choice list dialog. */
@Composable
fun ChoiceDialog(title: String, options: List<String>, selected: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    val c = HosTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = DialogShape,
        containerColor = c.card,
        title = { Text(title, color = c.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                options.forEachIndexed { i, o ->
                    Row(Modifier.fillMaxWidth()) {
                        HosChip(o, i == selected, { onPick(i); onDismiss() }, Modifier.fillMaxWidth().padding(vertical = 1.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Close"), color = c.dim) } },
    )
}
