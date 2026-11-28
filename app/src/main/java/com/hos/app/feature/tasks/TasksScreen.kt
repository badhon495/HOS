package com.hos.app.feature.tasks

import com.hos.app.core.i18n.tr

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

enum class TaskView(val label: String) { TODAY(tr("Today")), UPCOMING(tr("Upcoming")), CALENDAR(tr("Calendar")), INBOX(tr("Inbox")), ALL(tr("All")), DONE(tr("Done")) }

/** A view is either a smart view or a user list. */
data class TaskFilter(val view: TaskView? = TaskView.TODAY, val listId: Long? = null, val query: String = "")

@Immutable
data class TasksUiState(
    val isLoaded: Boolean = false,
    val filter: TaskFilter = TaskFilter(),
    val sections: List<Pair<String, List<TaskRow>>> = emptyList(),
    val lists: List<TaskList> = emptyList(),
    val todayCount: Int = 0,
)

class TasksViewModel(private val app: HosApplication) : ViewModel() {
    val today = Dates.today()
    private val dao = app.database.taskDao()
    val filter = MutableStateFlow(TaskFilter())
    /** Day picked in the calendar view; quick add uses it as the due date there. */
    var calendarDay by androidx.compose.runtime.mutableLongStateOf(today)

    val state = combine(filter, dao.observeOpen(), dao.observeCompleted(), dao.observeLists()) { f, open, done, lists ->
        val q = f.query.trim().lowercase()
        fun match(r: TaskRow) = q.isEmpty() || r.task.title.lowercase().contains(q) || r.task.notes.lowercase().contains(q) ||
            r.task.tags.lowercase().contains(q) || (r.habitName?.lowercase()?.contains(q) == true)
        val o = open.filter(::match)
        val sections: List<Pair<String, List<TaskRow>>> = when {
            f.listId != null -> listOf("" to o.filter { it.task.listId == f.listId })
            f.view == TaskView.TODAY -> listOf(
                tr("Overdue") to o.filter { (it.task.dueEpochDay ?: Long.MAX_VALUE) < today },
                tr("Today") to o.filter { it.task.dueEpochDay == today },
            )
            f.view == TaskView.UPCOMING -> o.filter { (it.task.dueEpochDay ?: 0) > today }
                .sortedWith(compareBy({ it.task.dueEpochDay }, { it.task.priority }))
                .groupBy { it.task.dueEpochDay!! }.map { (d, rows) -> Dates.relativeDay(d) to rows }
            f.view == TaskView.INBOX -> listOf("" to o.filter { it.task.dueEpochDay == null })
            f.view == TaskView.DONE -> listOf("" to done.filter(::match))
            else -> listOf("" to o)
        }.filter { it.second.isNotEmpty() }
        TasksUiState(true, f, sections, lists, open.count { (it.task.dueEpochDay ?: Long.MAX_VALUE) <= today })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TasksUiState())

    fun quickAdd(text: String) {
        val q = TaskRepository.parseQuickAdd(text, today)
        if (q.title.isBlank()) return
        val f = filter.value
        val due = q.dueEpochDay ?: when (f.view) { TaskView.TODAY -> today; TaskView.CALENDAR -> calendarDay; else -> null }
        app.applicationScope.launch { app.tasks.save(Task(title = q.title, priority = q.priority, dueEpochDay = due, dueMinute = q.dueMinute, tags = q.tags, listId = f.listId,
            repeatUnit = q.repeatUnit, repeatEvery = q.repeatEvery)) }
    }

    fun toggle(row: TaskRow, onUndo: (String, () -> Unit) -> Unit) = app.applicationScope.launch {
        if (row.task.completedAt != null) {
            app.tasks.uncomplete(row.task)
        } else {
            val spawned = app.tasks.complete(row.task)
            onUndo(if (spawned != null) tr("Done · next one scheduled") else tr("Task completed")) {
                app.applicationScope.launch {
                    app.tasks.uncomplete(row.task)
                    spawned?.let { id -> dao.task(id)?.let { app.tasks.delete(it) } }
                }
            }
        }
    }

    fun reschedule(t: Task, day: Long?) = app.applicationScope.launch { app.tasks.save(t.copy(dueEpochDay = day)) }
}

@Composable
fun TaskCheckbox(priority: Int, checked: Boolean, onClick: () -> Unit) {
    val c = HosTheme.colors
    val color = priorityColor(priority)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Checkbox, onClick = onClick)
            .semantics { contentDescription = if (checked) tr("Mark not done") else tr("Complete task") },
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

    Column(Modifier.fillMaxSize().background(c.bg)) {
        ScreenHeader(tr("Tasks"), subtitle = tr("{0} for today", s.todayCount)) {
            IconAction(HosIcons.Search, tr("Search")) { searching = !searching; if (!searching) vm.filter.value = vm.filter.value.copy(query = "") }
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
        val fieldColors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = c.sage, unfocusedBorderColor = c.line, focusedTextColor = c.text, unfocusedTextColor = c.text,
            focusedContainerColor = c.card, unfocusedContainerColor = c.card, cursorColor = c.sage,
        )
        if (searching) {
            OutlinedTextField(
                value = s.filter.query, onValueChange = { vm.filter.value = vm.filter.value.copy(query = it) },
                placeholder = { Text(tr("Search tasks"), color = c.faint) }, singleLine = true, shape = PillShape, colors = fieldColors,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
        } else if (s.filter.view != TaskView.DONE) {
            OutlinedTextField(
                value = input, onValueChange = { input = it },
                placeholder = { Text(tr("Add a task…  fri 5pm !1 #tag"), color = c.faint) },
                singleLine = true, shape = PillShape, colors = fieldColors,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { vm.quickAdd(input); input = "" }),
                trailingIcon = { IconAction(HosIcons.Plus, tr("Add")) { vm.quickAdd(input); input = "" } },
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
                        if (s.filter.view == TaskView.DONE) "list" else "sparkles",
                        if (s.filter.view == TaskView.DONE) tr("Nothing completed yet") else tr("All clear"),
                        tr("Add a task above. Try \"Call mum fri 6pm\", \"Pay rent every month 1/12\", !1–!4 for priority and #tag."),
                    )
                }
            }
            s.sections.forEach { (title, rows) ->
                if (title.isNotEmpty()) item(key = "h-$title") { SectionTitle(title) }
                items(rows, key = { it.task.id }) { row ->
                    SwipeTaskRow(
                        row = row, today = vm.today,
                        onToggle = { vm.toggle(row) { msg, undo -> snackbar?.show(msg, tr("Undo"), undo) } },
                        onReschedule = { rescheduleFor = row.task },
                        onOpen = { nav.navigate(Routes.taskEdit(row.task.id)) },
                    )
                }
            }
        }
    }

    rescheduleFor?.let { t ->
        ChoiceDialog(
            tr("Reschedule"), listOf(tr("Today"), tr("Tomorrow"), tr("Next week"), tr("Pick a date…"), tr("No date")), -1,
            onPick = { i ->
                when (i) {
                    0 -> vm.reschedule(t, vm.today)
                    1 -> vm.reschedule(t, vm.today + 1)
                    2 -> vm.reschedule(t, vm.today + 7)
                    3 -> pickDateFor = t
                    else -> vm.reschedule(t, null)
                }
            },
            onDismiss = { rescheduleFor = null },
        )
    }
    pickDateFor?.let { t -> DayPickerDialog(t.dueEpochDay ?: vm.today, { vm.reschedule(t, it) }, { pickDateFor = null }) }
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
                    IconAction(HosIcons.ChevronLeft, tr("Previous month"), { shift(-1) })
                    Text(Dates.month(month), fontSize = 15.sp, color = c.text, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    IconAction(HosIcons.ChevronRight, tr("Next month"), { shift(1) })
                }
                Row {
                    (0 until 7).forEach { i ->
                        Text(java.time.DayOfWeek.of(firstDow).plus(i.toLong()).getDisplayName(java.time.format.TextStyle.NARROW, com.hos.app.core.i18n.I18n.locale),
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
                                        .clickable(onClickLabel = tr("Show tasks")) { selected = day }
                                        .semantics { contentDescription = tr("{0}, {1} open tasks", Dates.relativeDay(day), open) },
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
        if (dayRows.isEmpty()) item(key = "dayEmpty") { Text(tr("Nothing due this day."), fontSize = 13.sp, color = c.faint, modifier = Modifier.padding(start = 4.dp)) }
        items(dayRows, key = { it.task.id }) { row ->
            SwipeTaskRow(
                row = row, today = vm.today,
                onToggle = { vm.toggle(row) { msg, undo -> snackbar?.show(msg, tr("Undo"), undo) } },
                onReschedule = { onReschedule(row.task) },
                onOpen = { nav.navigate(Routes.taskEdit(row.task.id)) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeTaskRow(row: TaskRow, today: Long, onToggle: () -> Unit, onReschedule: () -> Unit, onOpen: () -> Unit) {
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
        TaskRowContent(row, today, onToggle, onOpen)
    }
}

@Composable
fun TaskRowContent(row: TaskRow, today: Long, onToggle: () -> Unit, onOpen: () -> Unit) {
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
                t.dueEpochDay?.let { Dates.relativeDay(it) + (t.dueMinute?.let { m -> " " + Dates.time(m) } ?: "") },
                t.repeatUnit?.let { "↻" },
                t.remindAtMillis?.let { tr("Reminder") },
                row.habitName?.let { "◎ $it" },
                row.listName,
                if (row.subtaskCount > 0) "${row.subtaskDone}/${row.subtaskCount}" else null,
                t.tags.takeIf { it.isNotBlank() }?.split(',')?.joinToString(" ") { "#$it" },
            ).joinToString("  ·  ")
            if (meta.isNotEmpty()) Text(meta, fontSize = 12.sp, color = if (overdue) c.terra else c.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (t.priority < 4) {
            Spacer(Modifier.width(6.dp))
            Icon(HosIcons.Flag, tr("Priority {0}", t.priority), tint = priorityColor(t.priority), modifier = Modifier.size(16.dp))
        }
    }
}

