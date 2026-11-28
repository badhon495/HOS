package com.hos.app.feature.tasks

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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hos.app.HosApplication
import com.hos.app.core.database.Habit
import com.hos.app.core.database.LifeGoal
import com.hos.app.core.database.PeriodUnit
import com.hos.app.core.database.Task
import com.hos.app.core.time.Dates
import com.hos.app.ui.ChoiceDialog
import com.hos.app.ui.ConfirmDialog
import com.hos.app.ui.DayPickerDialog
import com.hos.app.ui.HosCard
import com.hos.app.ui.HosChip
import com.hos.app.ui.HosIcons
import com.hos.app.ui.HosTextField
import com.hos.app.ui.IconAction
import com.hos.app.ui.MinutePickerDialog
import com.hos.app.ui.PillButton
import com.hos.app.ui.ScreenHeader
import com.hos.app.ui.PillStyle
import com.hos.app.ui.SectionTitle
import com.hos.app.ui.SwitchRow
import com.hos.app.ui.ValueRow
import com.hos.app.ui.theme.HosTheme
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

private val repeatOptions = listOf(tr("Doesn't repeat"), tr("Daily"), tr("Weekly"), tr("Monthly"), tr("Yearly"))

@Composable
fun TaskEditorScreen(app: HosApplication, id: Long, presetHabitId: Long, onBack: () -> Unit, onFocus: (Long) -> Unit = {}) {
    val c = HosTheme.colors
    val dao = app.database.taskDao()
    val scope = rememberCoroutineScope()
    var loaded by remember { mutableStateOf(id == 0L) }
    var task by remember { mutableStateOf(Task(title = "", habitId = presetHabitId.takeIf { it > 0 }, dueEpochDay = if (presetHabitId > 0) null else Dates.today())) }
    var everyText by remember { mutableStateOf("1") }
    val newSubtasks = remember { mutableStateListOf<String>() }
    var subtaskInput by remember { mutableStateOf("") }
    var dialog by remember { mutableStateOf<String?>(null) }
    val askNotifications = com.hos.app.ui.rememberNotificationPermissionRequest()

    LaunchedEffect(id) {
        if (id != 0L) dao.task(id)?.let { task = it; everyText = it.repeatEvery.toString() }
        loaded = true
    }
    val lists by dao.observeLists().collectAsStateWithLifecycle(emptyList())
    val habits by app.database.habitDao().observeHabits().collectAsStateWithLifecycle(emptyList<Habit>())
    val goals by app.database.habitDao().observeGoals().collectAsStateWithLifecycle(emptyList<LifeGoal>())
    val subtasks by remember(id) { if (id != 0L) dao.observeSubtasks(id) else flowOf(emptyList()) }.collectAsStateWithLifecycle(emptyList())

    fun save() {
        val t = task.copy(title = task.title.trim(), repeatEvery = everyText.toIntOrNull()?.coerceAtLeast(1) ?: 1)
        if (t.title.isEmpty()) return
        app.applicationScope.launch {
            // The focus timer may have logged minutes while this screen was open.
            val savedId = app.tasks.save(t.copy(spentMinutes = dao.task(t.id)?.spentMinutes ?: t.spentMinutes))
            newSubtasks.forEachIndexed { i, s -> app.tasks.save(Task(title = s, parentId = savedId, position = i)) }
        }
        onBack()
    }

    Column(Modifier.fillMaxSize().background(c.bg).imePadding()) {
        ScreenHeader(if (id == 0L) tr("New task") else tr("Edit task"), onBack = onBack) {
            if (id != 0L) IconAction(HosIcons.Trash, tr("Delete"), { dialog = "delete" }, tint = c.terra)
        }
        if (!loaded) return@Column
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            HosTextField(task.title, { task = task.copy(title = it) }, tr("What needs doing?"))
            HosTextField(task.notes, { task = task.copy(notes = it) }, tr("Notes"), singleLine = false)

            SectionTitle(tr("Priority"))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (1..4).forEach { p ->
                    HosChip(if (p == 4) tr("None") else "P$p", task.priority == p, { task = task.copy(priority = p) }, color = com.hos.app.ui.priorityColor(p))
                }
            }

            SectionTitle(tr("When"))
            HosCard(padding = 8.dp) {
                ValueRow(tr("Due date"), task.dueEpochDay?.let { Dates.relativeDay(it) } ?: tr("None"), { dialog = "date" }, HosIcons.Calendar)
                if (task.dueEpochDay != null) {
                    ValueRow(tr("Time"), task.dueMinute?.let { Dates.time(it) } ?: tr("Any time"), { dialog = "time" })
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(4.dp)) {
                        HosChip(tr("Clear date"), false, { task = task.copy(dueEpochDay = null, dueMinute = null, repeatUnit = null) })
                        if (task.dueMinute != null) HosChip(tr("Clear time"), false, { task = task.copy(dueMinute = null) })
                    }
                }
                ValueRow(tr("Repeat"), task.repeatUnit?.let { Dates.unitName(it, everyText.toIntOrNull() ?: 1) } ?: tr("Doesn't repeat"), { dialog = "repeat" }, HosIcons.Repeat)
                if (task.repeatUnit != null) {
                    HosTextField(everyText, { everyText = it.filter(Char::isDigit).take(3) }, tr("Every how many?"), keyboardType = KeyboardType.Number)
                    SwitchRow(tr("Repeat from completion date"), task.repeatFromCompletion, { task = task.copy(repeatFromCompletion = it) }, tr("Otherwise from the due date"))
                }
                SwitchRow(
                    tr("Remind me"), task.remindAtMillis != null,
                    { on ->
                        if (on) askNotifications()
                        task = task.copy(
                            remindAtMillis = if (on) Dates.millis(task.dueEpochDay ?: Dates.today(), task.dueMinute ?: (9 * 60)) else null,
                        )
                    },
                    task.remindAtMillis?.let { tr("{0} at {1}", Dates.relativeDay(Dates.dayOf(it)), Dates.time(Dates.minuteOfDay(it))) },
                )
                if (task.remindAtMillis != null) ValueRow(tr("Reminder time"), Dates.time(Dates.minuteOfDay(task.remindAtMillis!!)), { dialog = "remind" }, HosIcons.Bell)
            }

            SectionTitle(tr("Focus"))
            HosCard(padding = 8.dp) {
                HosTextField(task.estimateMinutes?.toString() ?: "", { v -> task = task.copy(estimateMinutes = v.filter(Char::isDigit).take(4).toIntOrNull()) },
                    tr("Estimate (minutes)"), keyboardType = KeyboardType.Number)
                if (task.spentMinutes > 0) Text(
                    tr("Spent {0} min", task.spentMinutes) + (task.estimateMinutes?.let { tr(" of {0} estimated", it) } ?: ""),
                    fontSize = 13.sp, color = c.dim, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
                if (id != 0L) PillButton(tr("Start focus timer"), { onFocus(id) }, Modifier.padding(4.dp), PillStyle.TONAL)
            }

            SectionTitle(tr("Belongs to"))
            HosCard(padding = 8.dp) {
                val habit = habits.firstOrNull { it.id == task.habitId }
                val goal = habit?.let { h -> goals.firstOrNull { it.id == h.goalId } }
                ValueRow(tr("Habit"), habit?.name ?: tr("None"), { dialog = "habit" }, HosIcons.Target)
                ValueRow(tr("List"), lists.firstOrNull { it.id == task.listId }?.name ?: tr("None"), { dialog = "list" }, HosIcons.Tasks)
                HosTextField(task.tags, { task = task.copy(tags = it.replace(" ", "")) }, tr("Tags (comma separated)"))
            }

            SectionTitle(tr("Subtasks"))
            subtasks.forEach { st ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TaskCheckbox(4, st.completedAt != null) {
                        scope.launch { if (st.completedAt == null) app.tasks.complete(st) else app.tasks.uncomplete(st) }
                    }
                    Text(st.title, color = c.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    IconAction(HosIcons.Close, tr("Remove subtask"), { scope.launch { app.tasks.delete(st) } }, tint = c.faint)
                }
            }
            newSubtasks.forEachIndexed { i, st ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TaskCheckbox(4, false) {}
                    Text(st, color = c.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    IconAction(HosIcons.Close, tr("Remove subtask"), { newSubtasks.removeAt(i) }, tint = c.faint)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { HosTextField(subtaskInput, { subtaskInput = it }, tr("Add subtask")) }
                IconAction(HosIcons.Plus, tr("Add subtask"), {
                    if (subtaskInput.isNotBlank()) {
                        if (id != 0L) { val title = subtaskInput.trim(); scope.launch { app.tasks.save(Task(title = title, parentId = id)) } }
                        else newSubtasks += subtaskInput.trim()
                        subtaskInput = ""
                    }
                })
            }
            Spacer(Modifier.height(24.dp))
        }
        PillButton(tr("Save"), ::save, Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), enabled = task.title.isNotBlank())
    }

    when (dialog) {
        "date" -> DayPickerDialog(task.dueEpochDay ?: Dates.today(), { d ->
            val shift = task.remindAtMillis?.let { r -> (d - Dates.dayOf(r)) * 86_400_000L } ?: 0L
            task = task.copy(dueEpochDay = d, remindAtMillis = task.remindAtMillis?.plus(shift))
        }, { dialog = null })
        "time" -> MinutePickerDialog(task.dueMinute ?: (9 * 60), { m -> task = task.copy(dueMinute = m) }, { dialog = null })
        "remind" -> MinutePickerDialog(Dates.minuteOfDay(task.remindAtMillis!!), { m ->
            task = task.copy(remindAtMillis = Dates.millis(Dates.dayOf(task.remindAtMillis!!), m))
        }, { dialog = null })
        "repeat" -> ChoiceDialog(tr("Repeat"), repeatOptions, task.repeatUnit?.plus(1) ?: 0, { i ->
            task = task.copy(
                repeatUnit = when (i) { 1 -> PeriodUnit.DAY; 2 -> PeriodUnit.WEEK; 3 -> PeriodUnit.MONTH; 4 -> PeriodUnit.YEAR; else -> null },
                dueEpochDay = task.dueEpochDay ?: if (i > 0) Dates.today() else null,
            )
        }, { dialog = null })
        "habit" -> {
            val active = habits.filter { !it.isArchived }
            ChoiceDialog(tr("Habit"), listOf(tr("None")) + active.map { it.name },
                active.indexOfFirst { it.id == task.habitId } + 1, { i -> task = task.copy(habitId = if (i == 0) null else active[i - 1].id) }, { dialog = null })
        }
        "list" -> ChoiceDialog(tr("List"), listOf(tr("None")) + lists.map { it.name }, lists.indexOfFirst { it.id == task.listId } + 1,
            { i -> task = task.copy(listId = if (i == 0) null else lists[i - 1].id) }, { dialog = null })
        "delete" -> ConfirmDialog(tr("Delete task?"), tr("This also deletes its subtasks."), tr("Delete"), {
            app.applicationScope.launch { app.tasks.delete(task) }
            onBack()
        }, { dialog = null })
    }
}
