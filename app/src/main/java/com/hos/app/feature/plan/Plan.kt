package com.hos.app.feature.plan

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hos.app.HosApplication
import com.hos.app.core.database.HabitKind
import com.hos.app.core.datastore.AppSettings
import com.hos.app.core.habits.observeStats
import com.hos.app.core.habits.sharedStats
import com.hos.app.core.money.BudgetMath
import com.hos.app.core.time.Dates
import com.hos.app.feature.tasks.TaskCheckbox
import com.hos.app.ui.HosCard
import com.hos.app.ui.PillButton
import com.hos.app.ui.ScreenHeader
import com.hos.app.ui.SectionTitle
import com.hos.app.ui.paletteColor
import com.hos.app.ui.theme.HosTheme
import com.hos.app.ui.theme.ListRowShape
import kotlinx.coroutines.launch

private const val MAX_PICKS = 3

/** Suggested plan for [day]: overdue/due tasks by date then priority; due habits weakest first. */
object PlanSuggest {
    fun tasks(open: List<com.hos.app.core.database.Task>, day: Long): List<Long> =
        open.filter { it.parentId == null && it.completedAt == null && (it.dueEpochDay ?: Long.MAX_VALUE) <= day }
            .sortedWith(compareBy({ it.dueEpochDay }, { it.priority })).take(MAX_PICKS).map { it.id }

    fun habits(stats: List<com.hos.app.core.habits.HabitStats>): List<Long> =
        stats.filter { !it.habit.isArchived && it.dueToday && !it.doneToday }
            .sortedWith(compareBy({ it.scoreToday }, { it.habit.priority })).take(MAX_PICKS).map { it.habit.id }
}

/** Pick up to three tasks and three habits for [day]; they lead Home that day. */
@Composable
fun PlanScreen(app: HosApplication, day: Long, onBack: () -> Unit) {
    val c = HosTheme.colors
    val settings by app.prefs.settings.collectAsStateWithLifecycle(AppSettings())
    val tasksOrNull by remember { app.database.taskDao().observeOpen() }.collectAsStateWithLifecycle(null)
    val habitsOrNull by remember(day) { app.database.habitDao().observeStats(day) }.collectAsStateWithLifecycle(null)
    val tasks = tasksOrNull.orEmpty()
    val habits = habitsOrNull.orEmpty()
    var pickedTasks by remember { mutableStateOf(listOf<Long>()) }
    var pickedHabits by remember { mutableStateOf(listOf<Long>()) }
    var loaded by remember { mutableStateOf(false) }
    var suggested by remember { mutableStateOf(false) }
    // Decide between the saved plan and suggestions only once real data has arrived.
    val dataReady = tasksOrNull != null && habitsOrNull != null
    LaunchedEffect(settings.planDay, dataReady) {
        if (!loaded && dataReady && settings.hasSeenOnboarding != null) {
            if (settings.planDay == day) { pickedTasks = BudgetMath.ids(settings.planTasks).toList(); pickedHabits = BudgetMath.ids(settings.planHabits).toList() }
            else {
                pickedTasks = PlanSuggest.tasks(tasks.map { it.task }, day)
                pickedHabits = PlanSuggest.habits(habits)
                suggested = pickedTasks.isNotEmpty() || pickedHabits.isNotEmpty()
            }
            loaded = true
        }
    }
    val bills by androidx.compose.runtime.produceState(emptyList<String>(), day) {
        val m = app.database.moneyDao()
        value = m.allRecurring().filter { it.type == com.hos.app.core.database.TxnType.EXPENSE && Dates.dayOf(it.nextMillis) == day }
            .map { "${it.title.ifBlank { "Bill" }} · ${com.hos.app.core.money.Money.format(it.amountMinor, settings.currencySymbol, settings.symbolAfter)}" } +
            m.openDebtsWithDue().filter { it.dueEpochDay == day }
                .map { (if (it.iOwe) "Pay back ${it.person}" else "${it.person} owes you") + " · " + com.hos.app.core.money.Money.format(it.remainingMinor, settings.currencySymbol, settings.symbolAfter) }
    }
    fun toggle(list: List<Long>, id: Long) = if (id in list) list - id else if (list.size < MAX_PICKS) list + id else list
    // Tasks due by that day first, then the rest.
    val sorted = tasks.sortedWith(compareBy({ (it.task.dueEpochDay ?: Long.MAX_VALUE) > day }, { it.task.priority }))

    Column(Modifier.fillMaxSize().background(c.bg)) {
        ScreenHeader(if (day == Dates.today()) "Plan today" else "Plan tomorrow", subtitle = Dates.relativeDay(day) + " · pick up to 3 of each", onBack = onBack)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp)) {
            if (suggested) item {
                Text("Suggested from overdue and due tasks and your weakest habits. Change anything.", fontSize = 12.sp, color = c.sage, modifier = Modifier.padding(top = 4.dp))
            }
            if (bills.isNotEmpty()) item {
                HosCard(Modifier.padding(top = 10.dp)) {
                    Text("Also due ${Dates.relativeDay(day).lowercase()}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c.text)
                    bills.forEach { Text(it, fontSize = 13.sp, color = c.terra, modifier = Modifier.padding(top = 4.dp)) }
                }
            }
            item { SectionTitle("Tasks (${pickedTasks.size}/$MAX_PICKS)") }
            if (sorted.isEmpty()) item { Text("No open tasks.", fontSize = 13.sp, color = c.faint) }
            items(sorted, key = { "t${it.task.id}" }) { row ->
                val on = row.task.id in pickedTasks
                PickRow(row.task.title, row.task.dueEpochDay?.let { "due " + Dates.relativeDay(it) }, on) { pickedTasks = toggle(pickedTasks, row.task.id) }
            }
            item { SectionTitle("Habits (${pickedHabits.size}/$MAX_PICKS)") }
            items(habits.sortedByDescending { it.dueToday }, key = { "h${it.habit.id}" }) { st ->
                val on = st.habit.id in pickedHabits
                PickRow(st.habit.name, if (st.dueToday) "due " + Dates.relativeDay(day).lowercase() else null, on) { pickedHabits = toggle(pickedHabits, st.habit.id) }
            }
        }
        PillButton("Save plan", {
            app.applicationScope.launch { app.prefs.savePlan(day, pickedTasks, pickedHabits) }
            onBack()
        }, Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp))
    }
}

@Composable
private fun PickRow(title: String, meta: String?, on: Boolean, onClick: () -> Unit) {
    val c = HosTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(ListRowShape).background(if (on) c.sageSoft else c.card)
            .toggleable(value = on, role = Role.Checkbox, onValueChange = { onClick() }).padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        // The row is the checkbox for TalkBack; the inner one would announce "Complete task".
        Box(Modifier.clearAndSetSemantics {}) { TaskCheckbox(4, on, onClick) }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (meta != null) Text(meta, fontSize = 12.sp, color = c.faint)
        }
    }
}

/** Home card for today's plan; nothing when there is no plan for [today]. */
@Composable
fun TodayPlanCard(app: HosApplication, settings: AppSettings, today: Long, onEdit: () -> Unit, modifier: Modifier = Modifier) {
    val c = HosTheme.colors
    if (settings.planDay != today) return
    val taskIds = BudgetMath.ids(settings.planTasks)
    val habitIds = BudgetMath.ids(settings.planHabits)
    if (taskIds.isEmpty() && habitIds.isEmpty()) return
    val tasks by remember { app.database.taskDao().observeOpen() }.collectAsStateWithLifecycle(emptyList())
    val done by remember { app.database.taskDao().observeCompleted() }.collectAsStateWithLifecycle(emptyList())
    val habits by remember(today) { app.database.habitDao().sharedStats(today) }.collectAsStateWithLifecycle(emptyList())
    val planned = (tasks + done).filter { it.task.id in taskIds }.distinctBy { it.task.id }
    val plannedHabits = habits.filter { it.habit.id in habitIds }
    val total = planned.size + plannedHabits.size
    val finished = planned.count { it.task.completedAt != null } + plannedHabits.count { it.doneToday }
    HosCard(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Today's plan", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.text, modifier = Modifier.weight(1f))
            Text("$finished/$total", fontSize = 13.sp, color = if (finished == total) c.sage else c.dim)
            Spacer(Modifier.width(10.dp))
            Text("Edit", fontSize = 13.sp, color = c.sage, modifier = Modifier.clip(ListRowShape).clickable(onClick = onEdit).padding(6.dp))
        }
        planned.forEach { row ->
            val isDone = row.task.completedAt != null
            Row(verticalAlignment = Alignment.CenterVertically) {
                TaskCheckbox(row.task.priority, isDone) {
                    app.applicationScope.launch { if (isDone) app.tasks.uncomplete(row.task) else app.tasks.complete(row.task) }
                }
                Text(row.task.title, fontSize = 14.sp, color = if (isDone) c.faint else c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        plannedHabits.forEach { st ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                TaskCheckbox(4, st.doneToday) {
                    if (st.habit.kind == HabitKind.YES_NO) app.applicationScope.launch { app.habits.toggle(st.habit.id, today) }
                }
                Text(st.habit.name, fontSize = 14.sp, color = if (st.doneToday) c.faint else paletteColor(st.habit.color), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
