package com.hos.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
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
                Text("OK", color = HosTheme.colors.sage)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = HosTheme.colors.dim) } },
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
            TextButton(onClick = { onPick(state.hour * 60 + state.minute); onDismiss() }) { Text("OK", color = HosTheme.colors.sage) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = HosTheme.colors.dim) } },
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
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = c.dim) } },
    )
}

/**
 * Back (system gesture, or the returned function for the header arrow) asks before
 * dropping edits. [draft] is compared to its value when [ready] first turned true,
 * so leave out fields the screen fills in by itself after loading.
 */
@Composable
fun rememberDiscardGuard(draft: Any?, ready: Boolean, onBack: () -> Unit): () -> Unit {
    var baseline by remember { mutableStateOf<Any?>(null) }
    var hasBaseline by remember { mutableStateOf(false) }
    LaunchedEffect(ready) { if (ready && !hasBaseline) { baseline = draft; hasBaseline = true } }
    val dirty = hasBaseline && draft != baseline
    var asking by remember { mutableStateOf(false) }
    BackHandler(enabled = dirty) { asking = true }
    if (asking) ConfirmDialog("Discard changes?", "What you entered here won't be saved.", "Discard", onBack, { asking = false })
    return { if (dirty) asking = true else onBack() }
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
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                options.forEachIndexed { i, o ->
                    Row(Modifier.fillMaxWidth()) {
                        HosChip(o, i == selected, { onPick(i); onDismiss() }, Modifier.fillMaxWidth().padding(vertical = 1.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close", color = c.dim) } },
    )
}

/**
 * Asks for a backup password. With [confirmTwice] the password must be typed twice (when creating one).
 * Blank is allowed only when [allowBlank] (export without a password).
 */
@Composable
fun PasswordDialog(
    title: String, text: String, confirm: String, confirmTwice: Boolean, allowBlank: Boolean,
    onConfirm: (CharArray?) -> Unit, onDismiss: () -> Unit,
) {
    val c = HosTheme.colors
    var pw by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    val mismatch = confirmTwice && pw.isNotEmpty() && again.isNotEmpty() && pw != again
    val ok = (pw.isEmpty() && allowBlank) || (pw.length >= 4 && (!confirmTwice || pw == again))
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = DialogShape,
        containerColor = c.card,
        title = { Text(title, color = c.text) },
        text = {
            Column {
                Text(text, color = c.dim)
                HosTextField(pw, { pw = it }, "Password", password = true)
                if (confirmTwice) HosTextField(again, { again = it }, "Repeat password", password = true, supporting = if (mismatch) "Passwords don't match" else null)
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(pw.takeIf { it.isNotEmpty() }?.toCharArray()); onDismiss() }, enabled = ok) {
                Text(confirm, color = if (ok) c.sage else c.faint)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = c.dim) } },
    )
}
