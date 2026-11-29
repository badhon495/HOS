package com.hos.app.feature.habits

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hos.app.core.database.EntryValue
import com.hos.app.core.database.HabitKind
import com.hos.app.core.habits.HabitMath
import com.hos.app.core.habits.HabitStats
import com.hos.app.core.time.Dates
import com.hos.app.ui.HosChip
import com.hos.app.ui.HosIcons
import com.hos.app.ui.HosTextField
import com.hos.app.ui.paletteColor
import com.hos.app.ui.theme.DialogShape
import com.hos.app.ui.theme.HosTheme

/** One day cell: tap = quick toggle (or number dialog), long-press = full entry dialog. */
@Composable
fun CheckCell(
    stats: HabitStats,
    day: Long,
    onToggle: () -> Unit,
    onOpenEntry: () -> Unit,
    size: Dp = 36.dp,
) {
    val c = HosTheme.colors
    val haptic = LocalHapticFeedback.current
    val color = paletteColor(stats.habit.color)
    val value = stats.computedAt(day)
    val raw = if (day == stats.today) stats.todayRaw?.value else null
    val numerical = stats.habit.kind == HabitKind.NUMERICAL
    val done = stats.completedAt(day)
    // Cheap per cell (lists show ~5 per row): shaped background instead of a clip layer, a round unbounded ripple
    // in its place, and the spoken label built only when accessibility asks for it.
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .background(
                when {
                    numerical && done -> color
                    value == EntryValue.YES_MANUAL -> color
                    value == EntryValue.YES_AUTO -> color.copy(alpha = 0.25f)
                    else -> c.track
                },
                CircleShape,
            )
            .let { if (value == EntryValue.SKIP) it.border(1.5.dp, color, CircleShape) else it }
            .combinedClickable(
                interactionSource = null,
                indication = ripple(bounded = false, radius = size / 2),
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    if (numerical && (done || !HabitMath.isCounter(stats.habit))) onOpenEntry() else onToggle()
                },
                onLongClick = onOpenEntry,
            )
            .semantics {
                contentDescription = "${stats.habit.name}, ${Dates.relativeDay(day)}: " + when {
                    numerical -> if (value >= 0) "${value / 1000.0}" else "no entry"
                    value == EntryValue.YES_MANUAL -> "done"
                    value == EntryValue.YES_AUTO -> "covered by frequency"
                    value == EntryValue.SKIP -> "skipped"
                    else -> "not done"
                }
            },
    ) {
        when {
            numerical && value >= 0 -> Text(
                trimNumber(value / 1000.0), fontSize = com.hos.app.ui.cappedSp(11f), fontWeight = FontWeight.SemiBold,
                color = if (done) c.onSage else c.text, maxLines = 1,
            )
            value == EntryValue.YES_MANUAL -> Icon(HosIcons.Check, null, tint = c.onSage, modifier = Modifier.size(size * 0.5f))
            value == EntryValue.SKIP -> Text("–", color = color, fontSize = 14.sp)
            raw == null && day == stats.today -> Box(Modifier.size(6.dp).background(c.faint, CircleShape))
        }
    }
}

fun trimNumber(d: Double): String = if (d == Math.floor(d)) d.toLong().toString() else "%.1f".format(d)

/** Full entry editor (Loop's checkmark/number popup): value, skip, notes. */
@Composable
fun EntryDialog(
    stats: HabitStats,
    day: Long,
    skipEnabled: Boolean,
    onSave: (value: Int, notes: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = HosTheme.colors
    val h = stats.habit
    val numerical = h.kind == HabitKind.NUMERICAL
    val existingRaw = stats.computedAt(day)
    var choice by remember { mutableStateOf(if (existingRaw == EntryValue.YES_AUTO) EntryValue.UNKNOWN else existingRaw) }
    var number by remember { mutableStateOf(if (numerical && existingRaw >= 0) trimNumber(existingRaw / 1000.0) else "") }
    var notes by remember { mutableStateOf(if (day == stats.today) stats.todayRaw?.notes.orEmpty() else "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = DialogShape,
        containerColor = c.card,
        title = { Text("${h.name} · ${Dates.relativeDay(day)}", color = c.text, fontSize = 18.sp) },
        text = {
            Column {
                if (h.question.isNotBlank()) Text(h.question, color = c.dim, fontSize = 14.sp)
                Spacer(Modifier.height(8.dp))
                if (numerical) {
                    HosTextField(number, { number = it.filter { ch -> ch.isDigit() || ch == '.' } }, if (h.unit.isNotBlank()) "Amount (${h.unit})" else "Amount", keyboardType = KeyboardType.Decimal)
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HosChip("Done", choice == EntryValue.YES_MANUAL, { choice = EntryValue.YES_MANUAL })
                        HosChip("Not done", choice == EntryValue.NO, { choice = EntryValue.NO })
                        if (skipEnabled) HosChip("Skip", choice == EntryValue.SKIP, { choice = EntryValue.SKIP })
                    }
                }
                HosTextField(notes, { notes = it }, "Note (optional)", singleLine = false)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val v = if (numerical) number.toDoubleOrNull()?.let { (it * 1000).toInt() } ?: EntryValue.UNKNOWN else choice
                onSave(v, notes.trim())
                onDismiss()
            }) { Text("Save", color = c.sage) }
        },
        dismissButton = { TextButton(onClick = { onSave(EntryValue.UNKNOWN, ""); onDismiss() }) { Text("Clear", color = c.dim) } },
    )
}

@Composable
fun ScoreLabel(stats: HabitStats, modifier: Modifier = Modifier) {
    Text("${(stats.scoreToday * 100).toInt()}%", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = HosTheme.colors.text, modifier = modifier)
}

@Composable
fun HabitMeta(text: String) {
    Text(text, fontSize = 12.sp, color = HosTheme.colors.faint, maxLines = 1, modifier = Modifier.fillMaxWidth().padding(top = 2.dp))
}
