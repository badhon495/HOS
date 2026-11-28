package com.hos.app.feature.search

import com.hos.app.core.i18n.tr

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

private data class Results(val txns: List<TxnRow>, val tasks: List<TaskRow>, val habits: List<Habit>, val goals: List<LifeGoal>) {
    val isEmpty get() = txns.isEmpty() && tasks.isEmpty() && habits.isEmpty() && goals.isEmpty()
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
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(query) {
        val q = query.trim().removePrefix("#")
        if (q.length < 2) { results = null; return@LaunchedEffect }
        delay(250) // typing debounce; a new key cancels this effect
        results = Results(
            app.database.moneyDao().searchTxns(q), app.database.taskDao().search(q),
            app.database.habitDao().searchHabits(q), app.database.habitDao().searchGoals(q),
        )
    }

    Column(Modifier.fillMaxSize().background(c.bg).imePadding()) {
        ScreenHeader(tr("Search"), onBack = { nav.popBackStack() })
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true, shape = PillShape,
            placeholder = { Text(tr("Records, tasks, habits, goals, #tags"), color = c.faint) },
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = c.sage, unfocusedBorderColor = c.line, focusedTextColor = c.text,
                unfocusedTextColor = c.text, focusedContainerColor = c.card, unfocusedContainerColor = c.card, cursorColor = c.sage),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).focusRequester(focus),
        )
        val r = results
        LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            if (r == null) return@LazyColumn
            if (r.isEmpty) item { EmptyState("list", tr("Nothing found"), tr("Try a shorter word or a #tag.")) }
            if (r.goals.isNotEmpty()) {
                item { SectionTitle(tr("Life goals")) }
                items(r.goals, key = { "g${it.id}" }) { g -> Line(g.title, g.why) { nav.navigate(Routes.goalDetail(g.id)) } }
            }
            if (r.habits.isNotEmpty()) {
                item { SectionTitle(tr("Habits")) }
                items(r.habits, key = { "h${it.id}" }) { h -> Line(h.name, h.question) { nav.navigate(Routes.habitDetail(h.id)) } }
            }
            if (r.tasks.isNotEmpty()) {
                item { SectionTitle(tr("Tasks")) }
                items(r.tasks, key = { "t${it.task.id}" }) { row ->
                    Box(Modifier.padding(vertical = 3.dp)) {
                        TaskRowContent(row, today, onToggle = {
                            app.applicationScope.launch { if (row.task.completedAt == null) app.tasks.complete(row.task) else app.tasks.uncomplete(row.task) }
                        }, onOpen = { nav.navigate(Routes.taskEdit(row.task.id)) })
                    }
                }
            }
            if (r.txns.isNotEmpty()) {
                item { SectionTitle(tr("Records")) }
                items(r.txns, key = { "x${it.txn.id}" }) { row ->
                    Box(Modifier.padding(vertical = 2.dp).clip(ListRowShape).background(c.card).padding(horizontal = 10.dp)) {
                        TxnLine(row, settings) { nav.navigate(Routes.txn(id = row.txn.id)) }
                    }
                }
            }
        }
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
