package com.hos.app.feature.search

import com.hos.app.ui.money
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.hos.app.HosApplication
import com.hos.app.Routes
import com.hos.app.core.database.Habit
import com.hos.app.core.database.LifeGoal
import com.hos.app.core.database.TaskRow
import com.hos.app.core.database.TxnRow
import com.hos.app.core.datastore.AppSettings
import com.hos.app.core.time.Dates
import com.hos.app.feature.home.TxnLine
import com.hos.app.feature.tasks.TaskRowContent
import com.hos.app.ui.EmptyState
import com.hos.app.ui.ScreenHeader
import com.hos.app.ui.SectionTitle
import com.hos.app.ui.theme.HosTheme
import com.hos.app.ui.theme.ListRowShape
import com.hos.app.ui.theme.PillShape
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class Results(
    val txns: List<TxnRow>, val tasks: List<TaskRow>, val habits: List<Habit>, val goals: List<LifeGoal>,
    val notes: List<com.hos.app.core.database.DayNote> = emptyList(),
) {
    val isEmpty get() = txns.isEmpty() && tasks.isEmpty() && habits.isEmpty() && goals.isEmpty() && notes.isEmpty()
}

/** One box across records, tasks, habits and goals. */
@Composable
fun SearchScreen(app: HosApplication, nav: NavController) {
    val c = HosTheme.colors
    val settings by app.prefs.settings.collectAsStateWithLifecycle(AppSettings())
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<Results?>(null) }
    val focus = remember { FocusRequester() }
    val today = remember { Dates.today() }
    // Date range for records: 0 any time, 1 this month, 2 last 3 months, 3 this year, 4 custom [from, to] (inclusive days).
    var range by rememberSaveable { mutableStateOf(0) }
    var from by rememberSaveable { mutableStateOf(today - 30) }
    var to by rememberSaveable { mutableStateOf(today) }
    var picking by remember { mutableStateOf<String?>(null) }
    val span: Pair<Long, Long>? = when (range) {
        1 -> java.time.LocalDate.ofEpochDay(today).withDayOfMonth(1).toEpochDay() to today
        2 -> java.time.LocalDate.ofEpochDay(today).minusMonths(3).toEpochDay() to today
        3 -> java.time.LocalDate.ofEpochDay(today).withDayOfYear(1).toEpochDay() to today
        4 -> minOf(from, to) to maxOf(from, to)
        else -> null
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(query, span) {
        val q = query.trim().removePrefix("#")
        // With a date range, an empty box lists every record in it.
        if (q.length < 2 && !(span != null && q.isEmpty())) { results = null; return@LaunchedEffect }
        delay(250) // typing debounce; a new key cancels this effect
        val txns = if (span != null) app.database.moneyDao().searchTxnsBetween(q, Dates.startOfDay(span.first), Dates.startOfDay(span.second + 1))
            else app.database.moneyDao().searchTxns(q)
        results = if (q.isEmpty()) Results(txns, emptyList(), emptyList(), emptyList())
        else Results(txns, app.database.taskDao().search(q), app.database.habitDao().searchHabits(q), app.database.habitDao().searchGoals(q),
            app.database.habitDao().searchDayNotes(q))
    }

    Column(Modifier.fillMaxSize().background(c.bg).imePadding()) {
        ScreenHeader("Search", onBack = { nav.popBackStack() })
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true, shape = PillShape,
            placeholder = { Text("Records, tasks, habits, goals, #tags", color = c.faint) },
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.sage, unfocusedBorderColor = c.line, focusedTextColor = c.text,
                unfocusedTextColor = c.text, focusedContainerColor = c.card, unfocusedContainerColor = c.card, cursorColor = c.sage),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).focusRequester(focus),
        )
        androidx.compose.foundation.lazy.LazyRow(
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        ) {
            val labels = listOf("Any time", "This month", "Last 3 months", "This year",
                if (range == 4) "${Dates.shortDate(minOf(from, to))} – ${Dates.shortDate(maxOf(from, to))}" else "Pick dates…")
            items(labels.size) { i ->
                com.hos.app.ui.HosChip(labels[i], range == i, { if (i == 4) picking = "from" else range = i }, icon = if (i == 4) "list" else null)
            }
        }
        if (span != null) Text("Dates apply to records", fontSize = 11.sp, color = c.faint, modifier = Modifier.padding(horizontal = 20.dp))
        val r = results
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            if (r == null) return@LazyColumn
            if (r.isEmpty) item { EmptyState("list", "Nothing found", "Try a shorter word or a #tag.") }
            if (r.notes.isNotEmpty()) {
                item { SectionTitle("Check-ins") }
                items(r.notes, key = { "n${it.epochDay}" }) { n ->
                    Line((if (n.mood > 0) com.hos.app.feature.checkin.MOOD_FACES[n.mood - 1] + "  " else "") + Dates.relativeDay(n.epochDay), n.note) { nav.navigate(Routes.MOODS) }
                }
            }
            if (r.goals.isNotEmpty()) {
                item { SectionTitle("Life goals") }
                items(r.goals, key = { "g${it.id}" }) { g -> Line(g.title, g.why) { nav.navigate(Routes.goalDetail(g.id)) } }
            }
            if (r.habits.isNotEmpty()) {
                item { SectionTitle("Habits") }
                items(r.habits, key = { "h${it.id}" }) { h -> Line(h.name, h.question) { nav.navigate(Routes.habitDetail(h.id)) } }
            }
            if (r.tasks.isNotEmpty()) {
                item { SectionTitle("Tasks") }
                items(r.tasks, key = { "t${it.task.id}" }) { row ->
                    Box(Modifier.padding(vertical = 3.dp)) {
                        TaskRowContent(row, today, onToggle = {
                            app.applicationScope.launch { if (row.task.completedAt == null) app.tasks.complete(row.task) else app.tasks.uncomplete(row.task) }
                        }, onOpen = { nav.navigate(Routes.taskEdit(row.task.id)) })
                    }
                }
            }
            if (r.txns.isNotEmpty()) {
                item {
                    val spent = r.txns.filter { it.txn.type == com.hos.app.core.database.TxnType.EXPENSE }.sumOf { (it.txn.amountMinor * it.walletRate).toLong() }
                    val earned = r.txns.filter { it.txn.type == com.hos.app.core.database.TxnType.INCOME }.sumOf { (it.txn.amountMinor * it.walletRate).toLong() }
                    SectionTitle("Records (${r.txns.size}) · spent ${settings.money(spent)}" + if (earned > 0) " · earned ${settings.money(earned)}" else "")
                }
                items(r.txns, key = { "x${it.txn.id}" }) { row ->
                    Box(Modifier.padding(vertical = 2.dp).clip(ListRowShape).background(c.card).padding(horizontal = 10.dp)) {
                        TxnLine(row, settings) { nav.navigate(Routes.txn(id = row.txn.id)) }
                    }
                }
            }
        }
    }
    when (picking) {
        "from" -> com.hos.app.ui.DayPickerDialog(from, { from = it; picking = "to" }, { if (picking == "from") picking = null })
        "to" -> com.hos.app.ui.DayPickerDialog(maxOf(to, from), { to = it; range = 4 }, { picking = null })
    }
}

@Composable
private fun Line(title: String, sub: String, onClick: () -> Unit) {
    val c = HosTheme.colors
    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(ListRowShape).background(c.card).clickable(onClick = onClick).padding(14.dp)) {
        Text(title, fontSize = 15.sp, color = c.text)
        if (sub.isNotBlank()) Text(sub, fontSize = 12.sp, color = c.faint, maxLines = 1)
    }
}
