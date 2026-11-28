package com.hos.app.feature.habits

import com.hos.app.core.i18n.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hos.app.HosApplication
import com.hos.app.core.database.Habit
import com.hos.app.core.database.HabitKind
import com.hos.app.core.database.TargetType
import com.hos.app.core.habits.HabitMath
import com.hos.app.core.time.Dates
import com.hos.app.ui.ChoiceDialog
import com.hos.app.ui.ColorPicker
import com.hos.app.ui.ConfirmDialog
import com.hos.app.ui.HosCard
import com.hos.app.ui.HosChip
import com.hos.app.ui.HosIcons
import com.hos.app.ui.HosTextField
import com.hos.app.ui.IconAction
import com.hos.app.ui.MinutePickerDialog
import com.hos.app.ui.PillButton
import com.hos.app.ui.ScreenHeader
import com.hos.app.ui.SectionTitle
import com.hos.app.ui.Segmented
import com.hos.app.ui.SwitchRow
import com.hos.app.ui.ValueRow
import com.hos.app.ui.theme.HosTheme
import kotlinx.coroutines.launch

private val weekdayNames = listOf("M", "T", "W", "T", "F", "S", "S")

private enum class FreqPreset(val label: String) { DAILY(tr("Every day")), PER_WEEK(tr("Times per week")), PER_MONTH(tr("Times per month")), EVERY_N(tr("Every N days")), CUSTOM(tr("X times in Y days")) }

@Composable
fun HabitEditorScreen(app: HosApplication, id: Long, presetGoalId: Long, onBack: () -> Unit) {
    val c = HosTheme.colors
    val dao = app.database.habitDao()
    val goals by dao.observeGoals().collectAsStateWithLifecycle(emptyList())
    var h by remember { mutableStateOf(Habit(goalId = presetGoalId, name = "")) }
    var loaded by remember { mutableStateOf(id == 0L) }
    var numText by remember { mutableStateOf("1") }
    var denText by remember { mutableStateOf("1") }
    var preset by remember { mutableStateOf(FreqPreset.DAILY) }
    var targetText by remember { mutableStateOf("") }
    var dialog by remember { mutableStateOf<String?>(null) }
    val askNotifications = com.hos.app.ui.rememberNotificationPermissionRequest()

    LaunchedEffect(id) {
        if (id != 0L) dao.habit(id)?.let {
            h = it
            numText = it.freqNum.toString(); denText = it.freqDen.toString()
            preset = when {
                it.freqNum == 1 && it.freqDen == 1 -> FreqPreset.DAILY
                it.freqDen == 7 -> FreqPreset.PER_WEEK
                it.freqDen == 30 -> FreqPreset.PER_MONTH
                it.freqNum == 1 -> FreqPreset.EVERY_N
                else -> FreqPreset.CUSTOM
            }
            targetText = if (it.targetValue > 0) trimNumber(it.targetValue) else ""
        }
        loaded = true
    }
    LaunchedEffect(goals) {
        if (h.goalId == 0L) goals.firstOrNull { !it.isArchived }?.let { h = h.copy(goalId = it.id) }
    }

    fun frequency(): Pair<Int, Int> {
        val n = numText.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val d = denText.toIntOrNull()?.coerceAtLeast(1) ?: 1
        return when (preset) {
            FreqPreset.DAILY -> 1 to 1
            FreqPreset.PER_WEEK -> n.coerceAtMost(7) to 7
            FreqPreset.PER_MONTH -> n.coerceAtMost(30) to 30
            FreqPreset.EVERY_N -> 1 to d
            FreqPreset.CUSTOM -> n.coerceAtMost(d) to d
        }
    }
    val valid = h.name.isNotBlank() && h.goalId != 0L && (h.kind == HabitKind.YES_NO || (targetText.toDoubleOrNull() ?: 0.0) > 0)

    Column(Modifier.fillMaxSize().background(c.bg).imePadding()) {
        ScreenHeader(if (id == 0L) tr("New habit") else tr("Edit habit"), onBack = onBack) {
            if (id != 0L) IconAction(HosIcons.Trash, tr("Delete"), { dialog = "delete" }, tint = c.terra)
        }
        if (!loaded) return@Column
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            val goal = goals.firstOrNull { it.id == h.goalId }
            HosCard(padding = 8.dp) {
                ValueRow(tr("Life goal"), goal?.title ?: tr("Choose…"), { dialog = "goal" }, HosIcons.Target)
            }
            HosTextField(h.name, { h = h.copy(name = it) }, tr("Habit name, e.g. Walk 30 minutes"))
            HosTextField(h.question, { h = h.copy(question = it) }, tr("Question for reminders, e.g. Did you walk today?"))

            SectionTitle(tr("Type"))
            Segmented(listOf(tr("Yes / No"), tr("Measurable")), h.kind, { h = h.copy(kind = it) })
            if (h.kind == HabitKind.NUMERICAL) {
                Spacer(Modifier.height(8.dp))
                Segmented(listOf(tr("At least"), tr("At most")), h.targetType, { h = h.copy(targetType = it) })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) { HosTextField(targetText, { targetText = it.filter { ch -> ch.isDigit() || ch == '.' } }, tr("Target"), keyboardType = KeyboardType.Decimal) }
                    Column(Modifier.weight(1f)) { HosTextField(h.unit, { h = h.copy(unit = it) }, tr("Unit, e.g. pages")) }
                }
            }

            SectionTitle(tr("How often"))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FreqPreset.entries.chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { row.forEach { p -> HosChip(p.label, preset == p, { preset = p }) } }
                    }
                }
            }
            when (preset) {
                FreqPreset.PER_WEEK, FreqPreset.PER_MONTH -> HosTextField(numText, { numText = it.filter(Char::isDigit).take(2) }, tr("How many times"), keyboardType = KeyboardType.Number)
                FreqPreset.EVERY_N -> HosTextField(denText, { denText = it.filter(Char::isDigit).take(3) }, tr("Every how many days"), keyboardType = KeyboardType.Number)
                FreqPreset.CUSTOM -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) { HosTextField(numText, { numText = it.filter(Char::isDigit).take(3) }, tr("Times"), keyboardType = KeyboardType.Number) }
                    Column(Modifier.weight(1f)) { HosTextField(denText, { denText = it.filter(Char::isDigit).take(3) }, tr("In days"), keyboardType = KeyboardType.Number) }
                }
                else -> {}
            }
            val (fn, fd) = frequency()
            Text(HabitMath.frequencyLabel(fn, fd), color = c.dim, fontSize = 13.sp, modifier = Modifier.padding(4.dp))

            SectionTitle(tr("Priority"))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(tr("High"), tr("Medium"), tr("Low"), tr("Lowest")).forEachIndexed { i, l -> HosChip(l, h.priority == i + 1, { h = h.copy(priority = i + 1) }) }
            }

            SectionTitle(tr("Colour"))
            ColorPicker(h.color) { h = h.copy(color = it) }

            SectionTitle(tr("Reminder"))
            HosCard(padding = 8.dp) {
                SwitchRow(tr("Remind me"), h.reminderMinute != null, { if (it) askNotifications(); h = h.copy(reminderMinute = if (it) 8 * 60 else null) })
                if (h.reminderMinute != null) {
                    ValueRow(tr("Time"), Dates.time(h.reminderMinute!!), { dialog = "time" }, HosIcons.Bell)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(4.dp)) {
                        weekdayNames.forEachIndexed { i, n ->
                            val bit = 1 shl i
                            HosChip(n, h.reminderDays and bit != 0, { h = h.copy(reminderDays = h.reminderDays xor bit) })
                        }
                    }
                }
            }
            if (id != 0L) SwitchRow(tr("Archived"), h.isArchived, { h = h.copy(isArchived = it) }, tr("Hidden from lists, history kept"))
            Spacer(Modifier.height(24.dp))
        }
        PillButton(tr("Save"), {
            val (n, d) = frequency()
            val habit = h.copy(name = h.name.trim(), question = h.question.trim(), freqNum = n, freqDen = d, targetValue = targetText.toDoubleOrNull() ?: 0.0)
            app.applicationScope.launch { app.habits.saveHabit(habit) }
            onBack()
        }, Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), enabled = valid)
    }

    when (dialog) {
        "goal" -> {
            val active = goals.filter { !it.isArchived }
            ChoiceDialog(tr("Life goal"), active.map { it.title }, active.indexOfFirst { it.id == h.goalId }, { h = h.copy(goalId = active[it].id) }, { dialog = null })
        }
        "time" -> MinutePickerDialog(h.reminderMinute ?: 480, { h = h.copy(reminderMinute = it) }, { dialog = null })
        "delete" -> ConfirmDialog(tr("Delete habit?"), tr("All its history is deleted. Linked tasks are kept but unlinked. Archive instead to keep history."), tr("Delete"), {
            app.applicationScope.launch { app.habits.deleteHabit(h) }
            onBack()
        }, { dialog = null })
    }
}
