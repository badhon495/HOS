@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.hos.app.feature.tasks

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
import com.hos.app.ui.FormCard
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

private val repeatOptions = listOf("Doesn't repeat", "Daily", "Weekly", "Monthly", "Yearly")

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
    val openTasks by remember { dao.observeOpen() }.collectAsStateWithLifecycle(emptyList())
    val settingsNow by app.prefs.settings.collectAsStateWithLifecycle(com.hos.app.core.datastore.AppSettings())
    val estimateRatio by androidx.compose.runtime.produceState<Double?>(null) {
        value = com.hos.app.core.habits.EstimateMath.ratio(dao.estimateSamples().map { (it.estimateMinutes ?: 0) to it.spentMinutes })
    }
    var breaking by remember { mutableStateOf(false) }
    var suggested by remember { mutableStateOf<List<String>>(emptyList()) }
    val snackbarHere = com.hos.app.ui.LocalSnackbar.current
    val moneyDao = app.database.moneyDao()
    val expenseCats by remember { moneyDao.observeCategories() }.collectAsStateWithLifecycle(emptyList())
    val walletRows by remember { moneyDao.observeWalletBalances() }.collectAsStateWithLifecycle(emptyList())
    val costCats = expenseCats.filter { !it.isArchived && it.type == com.hos.app.core.database.TxnType.EXPENSE }
    val costWallets = walletRows.map { it.wallet }.filter { !it.isArchived }
    var costText by remember { mutableStateOf("") }
    LaunchedEffect(task.id, loaded) { if (loaded && costText.isEmpty()) task.costMinor?.let { costText = com.hos.app.core.money.Money.toInput(it) } }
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

    val guardedBack = com.hos.app.ui.rememberDiscardGuard(listOf(task, everyText, newSubtasks.toList(), subtaskInput.isNotBlank()), loaded, onBack)
    Column(Modifier.fillMaxSize().background(c.bg).imePadding()) {
        ScreenHeader(if (id == 0L) "New task" else "Edit task", onBack = guardedBack) {
            if (id != 0L) IconAction(HosIcons.Trash, "Delete", { dialog = "delete" }, tint = c.terra)
        }
        if (!loaded) return@Column
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            HosTextField(task.title, { task = task.copy(title = it) }, "What needs doing?")
            HosTextField(task.notes, { task = task.copy(notes = it) }, "Notes", singleLine = false)

            SectionTitle("Priority")
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                (1..4).forEach { p ->
                    HosChip(if (p == 4) "None" else "P$p", task.priority == p, { task = task.copy(priority = p) }, color = com.hos.app.ui.priorityColor(p))
                }
            }

            SectionTitle("When")
            FormCard {
                ValueRow("Due date", task.dueEpochDay?.let { Dates.relativeDay(it) } ?: "None", { dialog = "date" }, HosIcons.Calendar)
                if (task.dueEpochDay != null) {
                    ValueRow("Time", task.dueMinute?.let { Dates.time(it) } ?: "Any time", { dialog = "time" })
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(4.dp)) {
                        HosChip("Clear date", false, { task = task.copy(dueEpochDay = null, dueMinute = null, repeatUnit = null) })
                        if (task.dueMinute != null) HosChip("Clear time", false, { task = task.copy(dueMinute = null) })
                    }
                }
                ValueRow("Start date", task.startEpochDay?.let { Dates.relativeDay(it) } ?: "Now", { dialog = "start" }, HosIcons.Flag)
                if (task.startEpochDay != null) HosChip("Clear start date", false, { task = task.copy(startEpochDay = null) }, Modifier.padding(4.dp))
                ValueRow("Repeat", task.repeatUnit?.let { Dates.unitName(it, everyText.toIntOrNull() ?: 1) } ?: "Doesn't repeat", { dialog = "repeat" }, HosIcons.Repeat)
                if (task.repeatUnit != null) {
                    HosTextField(everyText, { everyText = it.filter(Char::isDigit).take(3) }, "Every how many?", keyboardType = KeyboardType.Number)
                    SwitchRow("Repeat from completion date", task.repeatFromCompletion, { task = task.copy(repeatFromCompletion = it) }, "Otherwise from the due date")
                }
                SwitchRow(
                    "Remind me", task.remindAtMillis != null,
                    { on ->
                        if (on) askNotifications()
                        task = task.copy(
                            remindAtMillis = if (on) Dates.millis(task.dueEpochDay ?: Dates.today(), task.dueMinute ?: (9 * 60)) else null,
                        )
                    },
                    task.remindAtMillis?.let { "${Dates.relativeDay(Dates.dayOf(it))} at ${Dates.time(Dates.minuteOfDay(it))}" },
                )
                // Reminder day is independent of the due date ("due Friday, remind me Thursday 8 PM").
                if (task.remindAtMillis != null) ValueRow("Reminder day", Dates.relativeDay(Dates.dayOf(task.remindAtMillis!!)), { dialog = "remindDay" }, HosIcons.Calendar)
                if (task.remindAtMillis != null) ValueRow("Reminder time", Dates.time(Dates.minuteOfDay(task.remindAtMillis!!)), { dialog = "remind" }, HosIcons.Bell)
            }

            SectionTitle("Focus")
            FormCard {
                HosTextField(task.estimateMinutes?.toString() ?: "", { v -> task = task.copy(estimateMinutes = v.filter(Char::isDigit).take(4).toIntOrNull()) },
                    "Estimate (minutes)", keyboardType = KeyboardType.Number)
                val ratio = estimateRatio
                val est = task.estimateMinutes
                if (ratio != null && est != null && est > 0) com.hos.app.core.habits.EstimateMath.describe(ratio)?.let { line ->
                    Text("$line — plan for about ${Math.round(est * ratio)} min.", fontSize = 12.sp, color = c.sage,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp))
                }
                if (task.spentMinutes > 0) Text(
                    "Spent ${task.spentMinutes} min" + (task.estimateMinutes?.let { " of $it estimated" } ?: ""),
                    fontSize = 13.sp, color = c.dim, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                )
                if (id != 0L) PillButton("Start focus timer", { onFocus(id) }, Modifier.padding(4.dp).align(Alignment.CenterHorizontally), PillStyle.TONAL)
            }

            SectionTitle("Cost")
            FormCard {
                HosTextField(costText, { v ->
                    costText = v.filter { it.isDigit() || it == '.' }
                    task = task.copy(costMinor = costText.toDoubleOrNull()?.let { com.hos.app.core.money.Money.toMinor(it) }?.takeIf { it > 0 })
                }, "Amount (optional)", keyboardType = KeyboardType.Decimal)
                if (task.costMinor != null) {
                    ValueRow("Category", costCats.firstOrNull { it.id == task.costCategoryId }?.name ?: "None", { dialog = "costCat" }, HosIcons.Grid)
                    ValueRow("Pay from", costWallets.firstOrNull { it.id == task.costWalletId }?.name ?: "First wallet", { dialog = "costWallet" }, HosIcons.Wallet)
                }
                Text("Ticking the task off records this expense. Un-ticking removes it.", fontSize = 12.sp, color = c.faint, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp))
            }

            SectionTitle("Belongs to")
            FormCard {
                val habit = habits.firstOrNull { it.id == task.habitId }
                val goal = habit?.let { h -> goals.firstOrNull { it.id == h.goalId } }
                ValueRow("Habit", habit?.name ?: "None", { dialog = "habit" }, HosIcons.Target)
                ValueRow("List", lists.firstOrNull { it.id == task.listId }?.name ?: "None", { dialog = "list" }, HosIcons.Tasks)
                HosTextField(task.tags, { task = task.copy(tags = it.replace(" ", "")) }, "Tags (comma separated)")
                // Only top-level open tasks that aren't this one (or waiting on it) can block it.
                val blockers = openTasks.map { it.task }.filter { it.id != task.id && it.blockedById != task.id && (task.id == 0L || it.parentId != task.id) }
                    .sortedByDescending { it.listId == task.listId && task.listId != null }
                ValueRow("Blocked by", blockers.firstOrNull { it.id == task.blockedById }?.title ?: "Nothing", { dialog = "blocker" }, HosIcons.Flag)
                SwitchRow("Someday", task.someday, { on -> task = task.copy(someday = on, dueEpochDay = if (on) null else task.dueEpochDay, remindAtMillis = if (on) null else task.remindAtMillis) },
                    "Park it out of Today and Upcoming until you bring it in")
                if (dialog == "blocker") ChoiceDialog("Blocked by", listOf("Nothing") + blockers.map { it.title }, blockers.indexOfFirst { it.id == task.blockedById } + 1,
                    { i -> task = task.copy(blockedById = if (i == 0) null else blockers[i - 1].id) }, { dialog = null })
            }

            SectionTitle("Subtasks")
            subtasks.forEach { st ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TaskCheckbox(4, st.completedAt != null) {
                        scope.launch { if (st.completedAt == null) app.tasks.complete(st) else app.tasks.uncomplete(st) }
                    }
                    Text(st.title, color = c.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    IconAction(HosIcons.Close, "Remove subtask", { scope.launch { app.tasks.delete(st) } }, tint = c.faint)
                }
            }
            newSubtasks.forEachIndexed { i, st ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TaskCheckbox(4, false) {}
                    Text(st, color = c.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    IconAction(HosIcons.Close, "Remove subtask", { newSubtasks.removeAt(i) }, tint = c.faint)
                }
            }
            if (settingsNow.geminiOn && settingsNow.geminiKeySealed.isNotEmpty() && task.title.isNotBlank()) {
                com.hos.app.ui.HosChip(if (breaking) "Asking Gemini…" else "✨ Break it down", false, {
                    if (breaking) return@HosChip
                    breaking = true
                    scope.launch {
                        val key = com.hos.app.core.backup.KeystoreBox.open(settingsNow.geminiKeySealed)
                        if (key == null) snackbarHere?.show("Gemini key couldn't be read — enter it again in Settings")
                        else {
                            runCatching { com.hos.app.core.ai.Gemini.subtasks(key, settingsNow.geminiModel, task.title, task.notes) }
                                .onSuccess { suggested = it }.onFailure { snackbarHere?.show(it.message ?: "Gemini didn't answer") }
                            key.fill(' ')
                        }
                        breaking = false
                    }
                }, Modifier.padding(vertical = 4.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { HosTextField(subtaskInput, { subtaskInput = it }, "Add subtask") }
                IconAction(HosIcons.Plus, "Add subtask", {
                    if (subtaskInput.isNotBlank()) {
                        if (id != 0L) { val title = subtaskInput.trim(); scope.launch { app.tasks.save(Task(title = title, parentId = id)) } }
                        else newSubtasks += subtaskInput.trim()
                        subtaskInput = ""
                    }
                })
            }
            Spacer(Modifier.height(24.dp))
        }
        PillButton("Save", ::save, Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), enabled = task.title.isNotBlank())
    }

    if (suggested.isNotEmpty()) {
        val picked = remember(suggested) { androidx.compose.runtime.mutableStateListOf<Boolean>().apply { addAll(suggested.map { true }) } }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { suggested = emptyList() }, containerColor = c.card,
            title = { Text("Suggested steps", color = c.text) },
            text = {
                Column {
                    suggested.forEachIndexed { i, step ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TaskCheckbox(4, picked[i]) { picked[i] = !picked[i] }
                            Text(step, fontSize = 14.sp, color = c.text)
                        }
                    }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    val chosen = suggested.filterIndexed { i, _ -> picked[i] }
                    if (id != 0L) scope.launch { chosen.forEachIndexed { i, t -> app.tasks.save(Task(title = t, parentId = id, position = subtasks.size + i)) } }
                    else newSubtasks += chosen
                    suggested = emptyList()
                }) { Text("Add ${picked.count { it }}", color = c.sage) }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { suggested = emptyList() }) { Text("Cancel", color = c.dim) } },
        )
    }

    when (dialog) {
        "costCat" -> ChoiceDialog("Category", listOf("None") + costCats.map { it.name }, costCats.indexOfFirst { it.id == task.costCategoryId } + 1,
            { i -> task = task.copy(costCategoryId = if (i == 0) null else costCats[i - 1].id) }, { dialog = null })
        "costWallet" -> ChoiceDialog("Pay from", listOf("First wallet") + costWallets.map { it.name }, costWallets.indexOfFirst { it.id == task.costWalletId } + 1,
            { i -> task = task.copy(costWalletId = if (i == 0) null else costWallets[i - 1].id) }, { dialog = null })
        "date" -> DayPickerDialog(task.dueEpochDay ?: Dates.today(), { d ->
            val shift = task.remindAtMillis?.let { r -> (d - Dates.dayOf(r)) * 86_400_000L } ?: 0L
            task = task.copy(dueEpochDay = d, remindAtMillis = task.remindAtMillis?.plus(shift))
        }, { dialog = null })
        // A start after the due date makes no sense: the due date moves with it.
        "start" -> DayPickerDialog(task.startEpochDay ?: Dates.today(), { d ->
            val due = task.dueEpochDay?.coerceAtLeast(d)
            val shift = (due ?: 0) - (task.dueEpochDay ?: 0)
            task = task.copy(startEpochDay = d, dueEpochDay = due, remindAtMillis = task.remindAtMillis?.plus(shift * 86_400_000L))
        }, { dialog = null })
        "time" -> MinutePickerDialog(task.dueMinute ?: (9 * 60), { m -> task = task.copy(dueMinute = m) }, { dialog = null })
        "remindDay" -> DayPickerDialog(Dates.dayOf(task.remindAtMillis!!), { d ->
            task = task.copy(remindAtMillis = Dates.millis(d, Dates.minuteOfDay(task.remindAtMillis!!)))
        }, { dialog = null })
        "remind" -> MinutePickerDialog(Dates.minuteOfDay(task.remindAtMillis!!), { m ->
            task = task.copy(remindAtMillis = Dates.millis(Dates.dayOf(task.remindAtMillis!!), m))
        }, { dialog = null })
        "repeat" -> ChoiceDialog("Repeat", repeatOptions, task.repeatUnit?.plus(1) ?: 0, { i ->
            task = task.copy(
                repeatUnit = when (i) { 1 -> PeriodUnit.DAY; 2 -> PeriodUnit.WEEK; 3 -> PeriodUnit.MONTH; 4 -> PeriodUnit.YEAR; else -> null },
                dueEpochDay = task.dueEpochDay ?: if (i > 0) Dates.today() else null,
            )
        }, { dialog = null })
        "habit" -> {
            val active = habits.filter { !it.isArchived }
            ChoiceDialog("Habit", listOf("None") + active.map { it.name },
                active.indexOfFirst { it.id == task.habitId } + 1, { i -> task = task.copy(habitId = if (i == 0) null else active[i - 1].id) }, { dialog = null })
        }
        "list" -> ChoiceDialog("List", listOf("None") + lists.map { it.name }, lists.indexOfFirst { it.id == task.listId } + 1,
            { i -> task = task.copy(listId = if (i == 0) null else lists[i - 1].id) }, { dialog = null })
        "delete" -> ConfirmDialog("Delete task?", "This also deletes its subtasks.", "Delete", {
            app.applicationScope.launch { app.tasks.delete(task) }
            onBack()
        }, { dialog = null })
    }
}
