package com.hos.app.feature.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.hos.app.HosApplication
import com.hos.app.Routes
import com.hos.app.core.database.Task
import com.hos.app.core.database.TaskList
import com.hos.app.core.database.TaskRepository
import com.hos.app.core.database.TaskRow
import com.hos.app.core.time.Dates
import androidx.compose.foundation.layout.height
import java.time.LocalDate
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import com.hos.app.ui.ChoiceDialog
import com.hos.app.ui.DayPickerDialog
import com.hos.app.ui.EmptyState
import com.hos.app.ui.HosChip
import com.hos.app.ui.HosIcons
import com.hos.app.ui.IconAction
import com.hos.app.ui.LocalSnackbar
import com.hos.app.ui.ScreenHeader
import com.hos.app.ui.SectionTitle
import com.hos.app.ui.priorityColor
import com.hos.app.ui.revealWhenLoaded
import com.hos.app.ui.theme.HosTheme
import com.hos.app.ui.theme.ListRowShape
import com.hos.app.ui.theme.PillShape
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class TaskView(val label: String) {
    TODAY("Today"), UPCOMING("Upcoming"), CALENDAR("Calendar"), MATRIX("Matrix"), INBOX("Inbox"), ALL("All"), SOMEDAY("Someday"), DONE("Done")
}

/** A list with a deadline shown as a project: progress, days left and the next task that can be done. */
data class ProjectInfo(val done: Int, val total: Int, val deadline: Long?, val next: TaskRow?)

/** A view is either a smart view or a user list. */
data class TaskFilter(
    val view: TaskView? = TaskView.TODAY, val listId: Long? = null, val query: String = "",
    /** At most one narrowing filter at a time: priority, tag or life goal. */
    val priority: Int? = null, val tag: String? = null, val goalId: Long? = null,
)

@Immutable
data class TasksUiState(
    val isLoaded: Boolean = false,
    val filter: TaskFilter = TaskFilter(),
    val sections: List<Pair<String, List<TaskRow>>> = emptyList(),
    val lists: List<TaskList> = emptyList(),
    val tags: List<String> = emptyList(),
    val todayCount: Int = 0,
    /** Open tasks due before today (for the roll-over card). */
    val overdue: List<TaskRow> = emptyList(),
    val project: ProjectInfo? = null,
)

class TasksViewModel(private val app: HosApplication) : ViewModel() {
    val today = Dates.today()
    private val dao = app.database.taskDao()
    val filter = MutableStateFlow(TaskFilter())
    /** Day picked in the calendar view; quick add uses it as the due date there. */
    var calendarDay by androidx.compose.runtime.mutableLongStateOf(today)

    val state = combine(filter, dao.observeOpen(), dao.observeCompleted(), dao.observeLists(), dao.observeSomeday()) { f, open, done, lists, someday ->
        val q = f.query.trim().lowercase()
        fun matchText(r: TaskRow) = q.isEmpty() || r.task.title.lowercase().contains(q) || r.task.notes.lowercase().contains(q) ||
            r.task.tags.lowercase().contains(q) || (r.habitName?.lowercase()?.contains(q) == true)
        fun narrow(r: TaskRow) = (f.priority == null || r.task.priority == f.priority) &&
            (f.tag == null || f.tag in r.task.tags.split(',').map { it.trim() }) && (f.goalId == null || r.goalId == f.goalId)
        fun match(r: TaskRow) = narrow(r) && matchText(r)
        val all = open.filter(::match)
        fun waiting(r: TaskRow) = (r.task.startEpochDay ?: today) > today
        // Not-started tasks only show in Upcoming and All.
        val o = all.filterNot(::waiting)
        val inList = if (f.listId != null) all.filter { it.task.listId == f.listId } else emptyList()
        // Next up: the most pressing task in the list that isn't waiting on another or on its start date.
        val next = inList.filter { it.blockedBy == null && !waiting(it) }.minWithOrNull(compareBy({ it.task.dueEpochDay ?: Long.MAX_VALUE }, { it.task.priority }, { it.task.position }))
        val sections: List<Pair<String, List<TaskRow>>> = when {
            f.listId != null -> listOf(
                "Next up" to listOfNotNull(next),
                "" to inList.filter { it != next && it.blockedBy == null },
                "Waiting on other tasks" to inList.filter { it.blockedBy != null },
            )
            f.view == TaskView.MATRIX -> com.hos.app.core.habits.Quadrant.entries.map { quad ->
                "${quad.title} · ${quad.hint}" to o.filter { com.hos.app.core.habits.Quadrant.of(it.task.priority, it.task.dueEpochDay, today) == quad }
                    .sortedWith(compareBy({ it.task.dueEpochDay ?: Long.MAX_VALUE }, { it.task.priority }))
            }
            f.view == TaskView.SOMEDAY -> listOf("" to someday.filter(::match))
            f.view == TaskView.TODAY -> listOf(
                "Overdue" to o.filter { (it.task.dueEpochDay ?: Long.MAX_VALUE) < today },
                "Today" to o.filter { it.task.dueEpochDay == today },
            )
            f.view == TaskView.UPCOMING -> {
                fun day(r: TaskRow) = r.task.dueEpochDay?.takeIf { it > today } ?: r.task.startEpochDay?.takeIf { it > today && r.task.dueEpochDay == null } ?: 0
                all.filter { day(it) > today }.sortedWith(compareBy({ day(it) }, { it.task.priority }))
                    .groupBy(::day).map { (d, rows) -> Dates.relativeDay(d) to rows }
            }
            f.view == TaskView.INBOX -> listOf("" to o.filter { it.task.dueEpochDay == null })
            f.view == TaskView.DONE -> listOf("" to done.filter(::match))
            else -> listOf("" to all)
        }.filter { it.second.isNotEmpty() }
        val project = f.listId?.let { id ->
            val doneHere = done.count { it.task.listId == id }
            ProjectInfo(doneHere, doneHere + open.count { it.task.listId == id }, lists.firstOrNull { it.id == id }?.deadlineEpochDay, next)
        }
        val active = open.filterNot(::waiting)
        val tags = open.flatMap { it.task.tags.split(',') }.map { it.trim() }.filter { it.isNotEmpty() }.distinct().sorted()
        TasksUiState(true, f, sections, lists, tags, active.count { (it.task.dueEpochDay ?: Long.MAX_VALUE) <= today },
            active.filter { (it.task.dueEpochDay ?: Long.MAX_VALUE) < today }, project)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TasksUiState())

    fun quickAdd(text: String) {
        val q = TaskRepository.parseQuickAdd(text, today)
        if (q.title.isBlank()) return
        val f = filter.value
        val someday = f.view == TaskView.SOMEDAY && q.dueEpochDay == null
        // A future start skips the view's default due date, so the task waits in Upcoming.
        val due = q.dueEpochDay ?: if (q.startEpochDay != null) null else when (f.view) { TaskView.TODAY -> today; TaskView.CALENDAR -> calendarDay; else -> null }
        app.applicationScope.launch { app.tasks.save(Task(title = q.title, priority = q.priority, dueEpochDay = due, dueMinute = q.dueMinute, tags = q.tags, listId = f.listId,
            repeatUnit = q.repeatUnit, repeatEvery = q.repeatEvery, someday = someday, startEpochDay = q.startEpochDay)) }
    }

    fun toggle(row: TaskRow, onUndo: (String, () -> Unit) -> Unit) = app.applicationScope.launch {
        if (row.task.completedAt != null) {
            app.tasks.uncomplete(row.task)
        } else {
            val spawned = app.tasks.complete(row.task)
            onUndo(if (spawned != null) "Done · next one scheduled" else "Task completed") {
                app.applicationScope.launch {
                    app.tasks.uncomplete(row.task)
                    spawned?.let { id -> dao.task(id)?.let { app.tasks.delete(it) } }
                }
            }
        }
    }

    /** A date brings a someday idea back into the everyday views. */
    fun reschedule(t: Task, day: Long?) = app.applicationScope.launch { app.tasks.save(t.copy(dueEpochDay = day, someday = if (day != null) false else t.someday)) }

    fun toSomeday(t: Task) = app.applicationScope.launch { app.tasks.save(t.copy(dueEpochDay = null, dueMinute = null, remindAtMillis = null, someday = true)) }

    fun rollAllToToday(rows: List<TaskRow>, onUndo: (String, () -> Unit) -> Unit) = app.applicationScope.launch {
        val before = rows.map { it.task }
        before.forEach { app.tasks.save(it.copy(dueEpochDay = today)) }
        onUndo("${before.size} moved to today") { app.applicationScope.launch { before.forEach { app.tasks.save(it) } } }
    }

    fun setDeadline(listId: Long, day: Long?) = app.applicationScope.launch { dao.setListDeadline(listId, day) }
}

/** Anchored to the row's ⋮; Delete last and in terra (it still asks to confirm). */
@Composable
private fun TaskActionsMenu(expanded: Boolean, done: Boolean, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val c = HosTheme.colors
    val options = if (done) listOf("Mark not done", "Edit", "Delete") else listOf("Complete", "Reschedule…", "Move to someday", "Edit", "Delete")
    androidx.compose.material3.DropdownMenu(expanded, onDismiss, containerColor = c.card) {
        options.forEach { o ->
            androidx.compose.material3.DropdownMenuItem(
                text = { Text(o, color = if (o == "Delete") c.terra else c.text) },
                onClick = { onDismiss(); onPick(o) },
            )
        }
    }
}

@Composable
fun TaskCheckbox(priority: Int, checked: Boolean, onClick: () -> Unit) {
    val c = HosTheme.colors
    // Done is always sage, whatever the priority.
    val color = if (checked) c.sage else priorityColor(priority)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Checkbox, onClick = onClick)
            .semantics { contentDescription = if (checked) "Mark not done" else "Complete task" },
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(24.dp).clip(CircleShape)
                .background(if (checked) color else color.copy(alpha = 0.10f))
                .border(2.dp, color, CircleShape),
        ) { if (checked) Icon(HosIcons.Check, null, tint = c.card, modifier = Modifier.size(14.dp)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TasksScreen(app: HosApplication, nav: NavController) {
    val vm: TasksViewModel = viewModel { TasksViewModel(app) }
    val s by vm.state.collectAsStateWithLifecycle()
    val c = HosTheme.colors
    val snackbar = LocalSnackbar.current
    var input by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var rescheduleFor by remember { mutableStateOf<Task?>(null) }
    var pickDateFor by remember { mutableStateOf<Task?>(null) }
    var reviewing by remember { mutableStateOf<List<Task>>(emptyList()) }
    var deadlineFor by remember { mutableStateOf<Long?>(null) }
    var pickDeadline by remember { mutableStateOf<Long?>(null) }
    var filtering by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<TaskRow?>(null) }
    var deleting by remember { mutableStateOf<Task?>(null) }
    var planAsk by remember { mutableStateOf(false) }
    var planBusy by remember { mutableStateOf(false) }
    var planOrder by remember { mutableStateOf<List<TaskRow>>(emptyList()) }
    val goals by app.database.habitDao().observeGoals().collectAsStateWithLifecycle(emptyList())
    val settings by app.prefs.settings.collectAsStateWithLifecycle(com.hos.app.core.datastore.AppSettings())
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val todayRows = s.sections.flatMap { it.second }

    Column(Modifier.fillMaxSize().background(c.bg)) {
        ScreenHeader("Tasks", subtitle = "${s.todayCount} for today") {
            if (settings.geminiOn && settings.geminiKeySealed.isNotEmpty() && s.filter.view == TaskView.TODAY && s.filter.listId == null && todayRows.size > 1)
                IconAction(HosIcons.Star, "Plan my day with Gemini") { if (!planBusy) planAsk = true }
            IconAction(HosIcons.Tag, "Filter") { filtering = true }
            if (settings.on(com.hos.app.core.datastore.Feature.ROUTINES)) IconAction(HosIcons.Repeat, "Routines") { nav.navigate(Routes.ROUTINES) }
            IconAction(HosIcons.Search, "Search") { searching = !searching; if (!searching) vm.filter.value = vm.filter.value.copy(query = "") }
            IconAction(HosIcons.Plus, "New task") { nav.navigate(Routes.taskEdit()) }
        }
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        ) {
            items(TaskView.entries.toList(), key = { it.name }) { v ->
                HosChip(v.label, s.filter.view == v && s.filter.listId == null, { vm.filter.value = vm.filter.value.copy(view = v, listId = null) })
            }
            items(s.lists, key = { "l${it.id}" }) { l ->
                HosChip(l.name, s.filter.listId == l.id, { vm.filter.value = vm.filter.value.copy(view = null, listId = l.id) })
            }
        }
        val f = s.filter
        val filterLabel = f.priority?.let { "Priority $it" } ?: f.tag?.let { "#$it" } ?: f.goalId?.let { id -> goals.firstOrNull { it.id == id }?.title }
        if (filterLabel != null) Row(Modifier.padding(horizontal = 16.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HosChip("Only $filterLabel", true, { filtering = true })
            HosChip("Clear filter", false, { vm.filter.value = f.copy(priority = null, tag = null, goalId = null) })
        }
        val fieldColors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = c.sage, unfocusedBorderColor = c.line, focusedTextColor = c.text, unfocusedTextColor = c.text,
            focusedContainerColor = c.card, unfocusedContainerColor = c.card, cursorColor = c.sage,
        )
        if (searching) {
            OutlinedTextField(
                value = s.filter.query, onValueChange = { vm.filter.value = vm.filter.value.copy(query = it) },
                placeholder = { Text("Search tasks", color = c.faint) }, singleLine = true, shape = PillShape, colors = fieldColors,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
        } else if (s.filter.view != TaskView.DONE) {
            OutlinedTextField(
                value = input, onValueChange = { input = it },
                placeholder = { Text("Add a task…  fri 5pm !1 #tag", color = c.faint) },
                singleLine = true, shape = PillShape, colors = fieldColors,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { vm.quickAdd(input); input = "" }),
                trailingIcon = { IconAction(HosIcons.Plus, "Add") { vm.quickAdd(input); input = "" } },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        if (s.filter.view == TaskView.CALENDAR && s.filter.listId == null) {
            TaskCalendar(app, vm, nav, onReschedule = { rescheduleFor = it })
        } else LazyColumn(
            modifier = Modifier.fillMaxSize().revealWhenLoaded(s.isLoaded),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        ) {
            if (s.sections.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        "list",
                        if (s.filter.view == TaskView.DONE) "Nothing completed yet" else "All clear",
                        "Add a task above. Try \"Call mum fri 6pm\", \"Pay rent every month 1/12\", !1–!4 for priority and #tag.",
                    )
                }
            }
            if (s.filter.view == TaskView.TODAY && s.filter.listId == null && s.overdue.isNotEmpty() && s.filter.query.isBlank()) item(key = "rollover") {
                com.hos.app.ui.HosCard(Modifier.padding(top = 8.dp)) {
                    Text("${s.overdue.size} task${if (s.overdue.size == 1) "" else "s"} from before today", fontSize = 15.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, color = c.text)
                    Text("Bring them into today, or decide on each.", fontSize = 12.sp, color = c.dim)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                        com.hos.app.ui.PillButton("Move all to today", { vm.rollAllToToday(s.overdue) { msg, undo -> snackbar?.show(msg, "Undo", undo) } }, style = com.hos.app.ui.PillStyle.TONAL)
                        com.hos.app.ui.PillButton("Review", { reviewing = s.overdue.map { it.task } }, style = com.hos.app.ui.PillStyle.OUTLINE)
                    }
                }
            }
            s.project?.let { p ->
                item(key = "project") {
                    com.hos.app.ui.HosCard(Modifier.padding(top = 8.dp), onClick = { deadlineFor = s.filter.listId }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${p.done} of ${p.total} done", fontSize = 15.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, color = c.text, modifier = Modifier.weight(1f))
                            Text(p.deadline?.let { d ->
                                val left = d - vm.today
                                when { left > 1 -> "$left days left"; left == 1L -> "Due tomorrow"; left == 0L -> "Due today"; else -> "${-left} days late" }
                            } ?: "Set a deadline", fontSize = 13.sp, color = if ((p.deadline ?: Long.MAX_VALUE) < vm.today) c.terra else c.sage)
                        }
                        com.hos.app.ui.ProgressBar(if (p.total == 0) 0f else p.done.toFloat() / p.total, Modifier.fillMaxWidth().padding(top = 8.dp))
                    }
                }
            }
            s.sections.forEach { (title, rows) ->
                if (title.isNotEmpty()) item(key = "h-$title") { SectionTitle(title) }
                items(rows, key = { it.task.id }) { row ->
                    SwipeTaskRow(
                        row = row, today = vm.today,
                        onToggle = { vm.toggle(row) { msg, undo -> snackbar?.show(msg, "Undo", undo) } },
                        onReschedule = { rescheduleFor = row.task },
                        onOpen = { nav.navigate(Routes.taskEdit(row.task.id)) },
                        onMore = { menuFor = row },
                        hideDay = title == row.task.dueEpochDay?.let { Dates.relativeDay(it) },
                        menu = {
                            TaskActionsMenu(menuFor?.task?.id == row.task.id, row.task.completedAt != null, { menuFor = null }) { action ->
                                val t = row.task
                                when (action) {
                                    "Complete", "Mark not done" -> vm.toggle(row) { msg, undo -> snackbar?.show(msg, "Undo", undo) }
                                    "Reschedule…" -> rescheduleFor = t
                                    "Move to someday" -> vm.toSomeday(t)
                                    "Edit" -> nav.navigate(Routes.taskEdit(t.id))
                                    "Delete" -> deleting = t
                                }
                            }
                        },
                    )
                }
            }
        }
    }

    deleting?.let { t ->
        com.hos.app.ui.ConfirmDialog("Delete task?", "\"${t.title}\" and its subtasks are deleted.", "Delete",
            { app.applicationScope.launch { app.tasks.delete(t) } }, { deleting = null })
    }
    if (filtering) {
        val f = s.filter
        val options = listOf("All tasks") + (1..3).map { "Priority $it" } + s.tags.map { "#$it" } + goals.filter { !it.isArchived }.map { "Goal: ${it.title}" }
        val activeGoals = goals.filter { !it.isArchived }
        val selected = when {
            f.priority != null -> f.priority
            f.tag != null -> 4 + s.tags.indexOf(f.tag)
            f.goalId != null -> 4 + s.tags.size + activeGoals.indexOfFirst { it.id == f.goalId }
            else -> 0
        }
        ChoiceDialog("Show only", options, selected, { i ->
            val clear = f.copy(priority = null, tag = null, goalId = null)
            vm.filter.value = when {
                i == 0 -> clear
                i <= 3 -> clear.copy(priority = i)
                i < 4 + s.tags.size -> clear.copy(tag = s.tags[i - 4])
                else -> clear.copy(goalId = activeGoals[i - 4 - s.tags.size].id)
            }
        }, { filtering = false })
    }
    if (planAsk) com.hos.app.ui.ConfirmDialog("Plan my day with Gemini?",
        "Sends the titles of ${todayRows.size} tasks to Gemini (no notes, dates or money) and suggests an order. The first three can become today's plan.", "Ask Gemini", {
            planBusy = true
            scope.launch {
                val key = com.hos.app.core.backup.KeystoreBox.open(settings.geminiKeySealed)
                if (key == null) snackbar?.show("Gemini key couldn't be read — enter it again in Settings")
                else {
                    runCatching { com.hos.app.core.ai.Gemini.order(key, settings.geminiModel, todayRows.map { it.task.title }) }
                        .onSuccess { order -> planOrder = order.map { todayRows[it] } }
                        .onFailure { snackbar?.show(it.message ?: "Gemini didn't answer") }
                    key.fill(' ')
                }
                planBusy = false
            }
        }, { planAsk = false })
    if (planOrder.isNotEmpty()) androidx.compose.material3.AlertDialog(
        onDismissRequest = { planOrder = emptyList() },
        containerColor = c.card,
        title = { Text("Suggested order", color = c.text) },
        text = {
            Column {
                planOrder.forEachIndexed { i, r -> Text("${i + 1}. ${r.task.title}", fontSize = 14.sp, color = if (i < 3) c.text else c.dim, modifier = Modifier.padding(vertical = 2.dp)) }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = {
            val habits = if (settings.planDay == vm.today) com.hos.app.core.money.BudgetMath.ids(settings.planHabits).toList() else emptyList()
            val picks = planOrder.take(3).map { it.task.id }
            app.applicationScope.launch { app.prefs.savePlan(vm.today, picks, habits) }
            snackbar?.show("Top 3 saved as today's plan")
            planOrder = emptyList()
        }) { Text("Plan the top 3", color = c.sage) } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { planOrder = emptyList() }) { Text("Close", color = c.dim) } },
    )
    rescheduleFor?.let { t ->
        ChoiceDialog(
            "Reschedule", listOf("Today", "Tomorrow", "Next week", "Pick a date…", "No date", "Someday"), -1,
            onPick = { i ->
                when (i) {
                    0 -> vm.reschedule(t, vm.today)
                    1 -> vm.reschedule(t, vm.today + 1)
                    2 -> vm.reschedule(t, vm.today + 7)
                    3 -> pickDateFor = t
                    4 -> vm.reschedule(t, null)
                    else -> vm.toSomeday(t)
                }
            },
            onDismiss = { rescheduleFor = null },
        )
    }
    pickDateFor?.let { t -> DayPickerDialog(t.dueEpochDay ?: vm.today, { vm.reschedule(t, it) }, { pickDateFor = null }) }
    // Review overdue tasks one at a time.
    reviewing.firstOrNull()?.let { t ->
        ChoiceDialog(
            "${t.title} · was due ${Dates.relativeDay(t.dueEpochDay ?: vm.today)} (${reviewing.size} left)",
            listOf("Today", "Tomorrow", "Next week", "Someday", "Delete it", "Leave as is"), -1,
            onPick = { i ->
                when (i) {
                    0 -> vm.reschedule(t, vm.today)
                    1 -> vm.reschedule(t, vm.today + 1)
                    2 -> vm.reschedule(t, vm.today + 7)
                    3 -> vm.toSomeday(t)
                    4 -> app.applicationScope.launch { app.tasks.delete(t) }
                }
                reviewing = reviewing.drop(1)
            },
            onDismiss = { if (reviewing.firstOrNull() == t) reviewing = emptyList() },
        )
    }
    deadlineFor?.let { id ->
        ChoiceDialog("Project deadline", listOf("Pick a date…", "No deadline"), -1, { i ->
            if (i == 0) pickDeadline = id else vm.setDeadline(id, null)
        }, { deadlineFor = null })
    }
    pickDeadline?.let { id ->
        DayPickerDialog(s.lists.firstOrNull { it.id == id }?.deadlineEpochDay ?: (vm.today + 14), { vm.setDeadline(id, it) }, { pickDeadline = null })
    }
}

/** Month grid of due dates; tap a day to see and work its tasks. */
@Composable
private fun TaskCalendar(app: HosApplication, vm: TasksViewModel, nav: NavController, onReschedule: (Task) -> Unit) {
    val c = HosTheme.colors
    val snackbar = LocalSnackbar.current
    val firstDow = app.prefs.settings.collectAsStateWithLifecycle(com.hos.app.core.datastore.AppSettings()).value.firstDayOfWeek
    var month by rememberSaveable { mutableLongStateOf(LocalDate.ofEpochDay(vm.today).withDayOfMonth(1).toEpochDay()) }
    var selected by vm::calendarDay
    val m = LocalDate.ofEpochDay(month)
    val end = m.plusMonths(1).toEpochDay()
    val rows by remember(month) { app.database.taskDao().observeDueBetween(month, end) }.collectAsStateWithLifecycle(emptyList())
    val byDay = remember(rows) { rows.groupBy { it.task.dueEpochDay!! } }
    fun shift(by: Long) {
        month = m.plusMonths(by).toEpochDay()
        val newEnd = LocalDate.ofEpochDay(month).plusMonths(1).toEpochDay()
        selected = if (vm.today in month until newEnd) vm.today else month
    }
    val dayRows = byDay[selected].orEmpty()

    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
        item(key = "cal") {
            Column(Modifier.clip(ListRowShape).background(c.card).padding(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconAction(HosIcons.ChevronLeft, "Previous month", { shift(-1) })
                    Text(Dates.month(month), fontSize = 15.sp, color = c.text, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    IconAction(HosIcons.ChevronRight, "Next month", { shift(1) })
                }
                Row {
                    (0 until 7).forEach { i ->
                        Text(java.time.DayOfWeek.of(firstDow).plus(i.toLong()).getDisplayName(java.time.format.TextStyle.NARROW, androidx.compose.ui.platform.LocalConfiguration.current.locales[0]),
                            fontSize = 11.sp, color = c.faint, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
                val lead = (m.dayOfWeek.value - firstDow + 7) % 7
                val cells = List(lead) { null } + (month until end).toList()
                cells.chunked(7).forEach { week ->
                    Row {
                        week.forEach { day ->
                            if (day == null) Spacer(Modifier.weight(1f).height(44.dp))
                            else {
                                val open = byDay[day].orEmpty().count { it.task.completedAt == null }
                                val any = byDay[day].orEmpty().isNotEmpty()
                                val isSel = day == selected
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.weight(1f).height(44.dp).clip(CircleShape)
                                        .background(if (isSel) c.sageSoft else androidx.compose.ui.graphics.Color.Transparent)
                                        .clickable(onClickLabel = "Show tasks") { selected = day }
                                        .semantics { contentDescription = "${Dates.relativeDay(day)}, $open open tasks" },
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    Text("${LocalDate.ofEpochDay(day).dayOfMonth}", fontSize = 14.sp,
                                        color = when { day == vm.today -> c.sage; day < vm.today && open > 0 -> c.terra; else -> c.text })
                                    Box(Modifier.size(5.dp).clip(CircleShape).background(when { open > 0 -> c.sage; any -> c.line; else -> androidx.compose.ui.graphics.Color.Transparent }))
                                }
                            }
                        }
                        repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        item(key = "dayTitle") { SectionTitle(Dates.relativeDay(selected)) }
        if (dayRows.isEmpty()) item(key = "dayEmpty") { Text("Nothing due this day.", fontSize = 13.sp, color = c.faint, modifier = Modifier.padding(start = 4.dp)) }
        items(dayRows, key = { it.task.id }) { row ->
            SwipeTaskRow(
                row = row, today = vm.today,
                onToggle = { vm.toggle(row) { msg, undo -> snackbar?.show(msg, "Undo", undo) } },
                onReschedule = { onReschedule(row.task) },
                onOpen = { nav.navigate(Routes.taskEdit(row.task.id)) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeTaskRow(row: TaskRow, today: Long, onToggle: () -> Unit, onReschedule: () -> Unit, onOpen: () -> Unit, onMore: (() -> Unit)? = null, hideDay: Boolean = false, menu: @Composable () -> Unit = {}) {
    val c = HosTheme.colors
    val toggle by rememberUpdatedState(onToggle)
    val reschedule by rememberUpdatedState(onReschedule)
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = {
            when (it) {
                SwipeToDismissBoxValue.StartToEnd -> toggle()
                SwipeToDismissBoxValue.EndToStart -> reschedule()
                else -> {}
            }
            false // row stays; the list itself removes completed tasks
        },
    )
    SwipeToDismissBox(
        state = state,
        modifier = Modifier.padding(vertical = 3.dp),
        enableDismissFromEndToStart = row.task.completedAt == null,
        backgroundContent = {
            val toEnd = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (toEnd) Arrangement.Start else Arrangement.End,
                modifier = Modifier.fillMaxSize().clip(ListRowShape).background(if (toEnd) c.sageSoft else c.terraSoft).padding(horizontal = 20.dp),
            ) {
                Icon(if (toEnd) HosIcons.Check else HosIcons.Calendar, null, tint = c.text)
            }
        },
    ) {
        TaskRowContent(row, today, onToggle, onOpen, onMore ?: onReschedule, hideDay, menu)
    }
}

@Composable
fun TaskRowContent(row: TaskRow, today: Long, onToggle: () -> Unit, onOpen: () -> Unit, onMore: (() -> Unit)? = null, hideDay: Boolean = false, menu: @Composable () -> Unit = {}) {
    val c = HosTheme.colors
    val t = row.task
    val done = t.completedAt != null
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clip(ListRowShape).background(c.card).clickable(onClick = onOpen).padding(start = 4.dp, end = 14.dp, top = 4.dp, bottom = 4.dp),
    ) {
        TaskCheckbox(t.priority, done, onToggle)
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(
                t.title, fontSize = 15.sp, color = if (done) c.faint else c.text, maxLines = 2, overflow = TextOverflow.Ellipsis,
                textDecoration = if (done) TextDecoration.LineThrough else null,
            )
            val overdue = !done && t.dueEpochDay != null && t.dueEpochDay < today
            val meta = listOfNotNull(
                t.startEpochDay?.takeIf { !done && it > today }?.let { "Starts " + Dates.relativeDay(it) },
                // hideDay: the section header already names the day.
                t.dueEpochDay?.let { (if (hideDay) "" else Dates.relativeDay(it) + " ") + (t.dueMinute?.let { m -> Dates.time(m) } ?: "") }?.trim()?.takeIf { it.isNotEmpty() },
                t.repeatUnit?.let { "↻" },
                t.costMinor?.let { "cost " + com.hos.app.core.money.Money.format(it, "", false) },
                row.blockedBy?.let { "⛓ waiting on $it" },
                t.remindAtMillis?.let { "Reminder" },
                row.habitName?.let { "◎ $it" },
                row.listName,
                if (row.subtaskCount > 0) "${row.subtaskDone}/${row.subtaskCount}" else null,
                t.tags.takeIf { it.isNotBlank() }?.split(',')?.joinToString(" ") { "#$it" },
            ).joinToString("  ·  ")
            if (meta.isNotEmpty()) Text(meta, fontSize = 12.sp, color = if (overdue) c.terra else c.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (t.priority < 4) {
            Spacer(Modifier.width(6.dp))
            Icon(HosIcons.Flag, "Priority ${t.priority}", tint = priorityColor(t.priority), modifier = Modifier.size(16.dp))
        }
        // Visible twin of the swipe gestures, so nothing depends on remembering them.
        if (onMore != null) Box { IconAction(HosIcons.More, "Task actions", onMore, tint = c.faint); menu() }
    }
}

