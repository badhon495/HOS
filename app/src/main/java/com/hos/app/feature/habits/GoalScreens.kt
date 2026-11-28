package com.hos.app.feature.habits

import com.hos.app.core.i18n.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.hos.app.HosApplication
import com.hos.app.Routes
import com.hos.app.core.database.LifeGoal
import com.hos.app.core.datastore.AppSettings
import com.hos.app.feature.tasks.TaskRowContent
import com.hos.app.ui.ProgressBar
import com.hos.app.ui.money
import com.hos.app.core.habits.observeStats
import com.hos.app.core.time.Dates
import com.hos.app.ui.ColorPicker
import com.hos.app.ui.ConfirmDialog
import com.hos.app.ui.DayPickerDialog
import com.hos.app.ui.IconBadge
import com.hos.app.ui.IconPicker
import com.hos.app.ui.EmptyState
import com.hos.app.ui.HosCard
import com.hos.app.ui.HosChip
import com.hos.app.ui.HosIcons
import com.hos.app.ui.HosTextField
import com.hos.app.ui.IconAction
import com.hos.app.ui.LocalSnackbar
import com.hos.app.ui.PillButton
import com.hos.app.ui.ProgressRing
import com.hos.app.ui.ScreenHeader
import com.hos.app.ui.SectionTitle
import com.hos.app.ui.SwitchRow
import com.hos.app.ui.ValueRow
import com.hos.app.ui.paletteColor
import com.hos.app.ui.theme.HosTheme
import kotlinx.coroutines.launch

@Composable
fun GoalsScreen(app: HosApplication, nav: NavController) {
    val c = HosTheme.colors
    val dao = app.database.habitDao()
    val today = remember { Dates.today() }
    val goals by dao.observeGoals().collectAsStateWithLifecycle(emptyList())
    val stats by remember { dao.observeStats(today) }.collectAsStateWithLifecycle(emptyList())
    val openTasks by app.database.taskDao().observeOpen().collectAsStateWithLifecycle(emptyList())

    Column(Modifier.fillMaxSize().background(c.bg)) {
        ScreenHeader(tr("Life goals"), subtitle = tr("Why your habits exist"), onBack = { nav.popBackStack() }) {
            IconAction(HosIcons.Plus, "New goal") { nav.navigate(Routes.goalEdit()) }
        }
        LazyColumn(contentPadding = PaddingValues(16.dp)) {
            if (goals.isEmpty()) {
                item { EmptyState("target", "No life goals yet", "A goal is the reason behind your habits.", action = "New goal", onAction = { nav.navigate(Routes.goalEdit()) }) }
            }
            items(goals, key = { it.id }) { g ->
                val hs = stats.filter { it.habit.goalId == g.id }
                val habitIds = hs.map { it.habit.id }.toSet()
                val tasks = openTasks.count { it.task.habitId in habitIds }
                val avg = if (hs.isEmpty()) 0.0 else hs.sumOf { it.scoreToday } / hs.size
                HosCard(Modifier.padding(bottom = 10.dp), onClick = { nav.navigate(Routes.goalDetail(g.id)) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(g.emoji, paletteColor(g.color), 44.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(g.title + if (g.isArchived) tr(" (archived)") else "", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = c.text)
                            if (g.why.isNotBlank()) Text(g.why, fontSize = 13.sp, color = c.dim, maxLines = 2)
                            Text(
                                listOfNotNull(
                                    tr("{0} habits", hs.size), tr("{0} open tasks", tasks),
                                    g.targetEpochDay?.let { tr("by {0}", Dates.shortDate(it)) },
                                ).joinToString(" · "),
                                fontSize = 12.sp, color = c.faint, modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        ProgressRing(avg.toFloat(), size = 46.dp, color = paletteColor(g.color), label = tr("Average strength {0}%", (avg * 100).toInt())) {
                            Text("${(avg * 100).toInt()}%", fontSize = 11.sp, color = c.text)
                        }
                    }
                    if (hs.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        hs.forEach { h ->
                            Text("• ${h.habit.name}", fontSize = 13.sp, color = c.dim, modifier = Modifier.padding(vertical = 1.dp))
                        }
                    }
                    PillButton("Add habit", { nav.navigate(Routes.habitEdit(goalId = g.id)) }, Modifier.padding(top = 10.dp), com.hos.app.ui.PillStyle.TONAL, HosIcons.Plus)
                }
            }
        }
    }
}

/** One goal end to end: its habits' strength, the tasks under them, and savings put toward it. */
@Composable
fun GoalDetailScreen(app: HosApplication, id: Long, nav: NavController) {
    val c = HosTheme.colors
    val dao = app.database.habitDao()
    val today = remember { Dates.today() }
    val goals by dao.observeGoals().collectAsStateWithLifecycle(null)
    val stats by remember { dao.observeStats(today, includeArchived = true) }.collectAsStateWithLifecycle(emptyList())
    val tasks by remember(id) { app.database.taskDao().observeForGoal(id) }.collectAsStateWithLifecycle(emptyList())
    val wallets by app.database.moneyDao().observeWalletBalances().collectAsStateWithLifecycle(emptyList())
    val settings by app.prefs.settings.collectAsStateWithLifecycle(AppSettings())
    val g = goals?.firstOrNull { it.id == id }
    LaunchedEffect(goals) { if (goals != null && g == null) nav.popBackStack() }
    if (g == null) { Column(Modifier.fillMaxSize().background(c.bg)) {}; return }
    val color = paletteColor(g.color)
    val hs = stats.filter { it.habit.goalId == id && !it.habit.isArchived }
    val avg = if (hs.isEmpty()) 0.0 else hs.sumOf { it.scoreToday } / hs.size
    val open = tasks.filter { it.task.completedAt == null }
    val savings = wallets.filter { it.wallet.goalId == id && !it.wallet.isArchived }

    LazyColumn(Modifier.fillMaxSize().background(c.bg), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp)) {
        item {
            ScreenHeader(g.title, subtitle = g.targetEpochDay?.let { d ->
                val left = d - today
                if (left >= 0) tr("{0} days left · by {1}", left, Dates.shortDate(d)) else tr("Target date passed {0}", Dates.shortDate(d))
            }, onBack = { nav.popBackStack() }) {
                IconAction(HosIcons.Edit, "Edit goal") { nav.navigate(Routes.goalEdit(g.id)) }
            }
        }
        item {
            HosCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ProgressRing(avg.toFloat(), size = 72.dp, color = color, label = tr("Average habit strength {0}%", (avg * 100).toInt())) {
                        Text("${(avg * 100).toInt()}%", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = c.text)
                    }
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(tr("{0}/{1} habits done today", hs.count { it.doneToday }, hs.count { it.dueToday }), fontSize = 14.sp, color = c.text)
                        Text(tr("{0} of {1} tasks done", tasks.size - open.size, tasks.size), fontSize = 14.sp, color = c.text)
                        if (savings.isNotEmpty()) Text(tr("{0} saved", settings.money(savings.sumOf { it.balance })), fontSize = 14.sp, color = c.text)
                    }
                }
                if (g.why.isNotBlank()) Text(g.why, color = c.dim, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
            }
        }
        item { SectionTitle("Habits", action = "Add", onAction = { nav.navigate(Routes.habitEdit(goalId = g.id)) }) }
        if (hs.isEmpty()) item { Text(tr("No habits yet. Add the first small step."), fontSize = 13.sp, color = c.faint, modifier = Modifier.padding(start = 4.dp)) }
        items(hs, key = { "h${it.habit.id}" }) { h ->
            HosCard(Modifier.padding(bottom = 8.dp), onClick = { nav.navigate(Routes.habitDetail(h.habit.id)) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(h.habit.name, fontSize = 15.sp, color = c.text)
                        Text(tr("streak {0}", h.currentStreak) + " · ${if (h.doneToday) tr("done today") else if (h.dueToday) tr("due today") else tr("not due today")}", fontSize = 12.sp, color = c.faint)
                    }
                    Text("${(h.scoreToday * 100).toInt()}%", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = color)
                }
                ProgressBar(h.scoreToday.toFloat(), Modifier.fillMaxWidth().padding(top = 8.dp), color)
            }
        }
        if (savings.isNotEmpty()) {
            item { SectionTitle(tr("Savings")) }
            items(savings, key = { "w${it.wallet.id}" }) { wb ->
                HosCard(Modifier.padding(bottom = 8.dp), onClick = { nav.navigate(Routes.WALLETS) }) {
                    val goalMinor = wb.wallet.goalMinor
                    Text(wb.wallet.name, fontSize = 15.sp, color = c.text)
                    Text(settings.money(wb.balance) + (goalMinor?.let { tr(" of ") + settings.money(it) } ?: ""), fontSize = 13.sp, color = c.dim)
                    if (goalMinor != null && goalMinor > 0) ProgressBar((wb.balance.toFloat() / goalMinor).coerceIn(0f, 1f), Modifier.fillMaxWidth().padding(top = 8.dp), color)
                }
            }
        }
        item { SectionTitle(tr("Open tasks")) }
        if (open.isEmpty()) item { Text(tr("No open tasks. Add tasks from a habit."), fontSize = 13.sp, color = c.faint, modifier = Modifier.padding(start = 4.dp)) }
        items(open, key = { "t${it.task.id}" }) { row ->
            Column(Modifier.padding(vertical = 3.dp)) {
                TaskRowContent(row, today, onToggle = { app.applicationScope.launch { app.tasks.complete(row.task) } }, onOpen = { nav.navigate(Routes.taskEdit(row.task.id)) })
            }
        }
    }
}

@Composable
fun GoalEditorScreen(app: HosApplication, id: Long, thenHabit: Boolean, nav: NavController) {
    val c = HosTheme.colors
    val dao = app.database.habitDao()
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    var goal by remember { mutableStateOf(LifeGoal(title = "")) }
    var loaded by remember { mutableStateOf(id == 0L) }
    var dialog by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(id) { if (id != 0L) dao.goal(id)?.let { goal = it }; loaded = true }

    Column(Modifier.fillMaxSize().background(c.bg).imePadding()) {
        ScreenHeader(if (id == 0L) tr("New life goal") else tr("Edit goal"), onBack = { nav.popBackStack() }) {
            if (id != 0L) IconAction(HosIcons.Trash, tr("Delete"), { dialog = "delete" }, tint = c.terra)
        }
        if (!loaded) return@Column
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            if (thenHabit) {
                Text(tr("Habits live under a life goal. Name what you're working toward first."), color = c.dim, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
            }
            HosTextField(goal.title, { goal = goal.copy(title = it) }, tr("Goal, e.g. Be healthy and strong"))
            HosTextField(goal.why, { goal = goal.copy(why = it) }, tr("Why does it matter?"), singleLine = false)
            SectionTitle(tr("Icon"))
            IconPicker(goal.emoji) { goal = goal.copy(emoji = it) }
            SectionTitle(tr("Colour"))
            ColorPicker(goal.color) { goal = goal.copy(color = it) }
            SectionTitle(tr("Target date"))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { ValueRow(tr("By"), goal.targetEpochDay?.let { Dates.shortDate(it) } ?: tr("No deadline"), { dialog = "date" }, HosIcons.Calendar) }
                if (goal.targetEpochDay != null) HosChip(tr("Clear"), false, { goal = goal.copy(targetEpochDay = null) })
            }
            if (id != 0L) SwitchRow(tr("Archived"), goal.isArchived, { goal = goal.copy(isArchived = it) })
            Spacer(Modifier.height(24.dp))
        }
        PillButton(
            if (thenHabit && id == 0L) tr("Save & add a habit") else tr("Save"),
            {
                val g = goal.copy(title = goal.title.trim())
                scope.launch {
                    val newId = dao.upsertGoal(g)
                    val goalId = if (g.id == 0L) newId else g.id
                    nav.popBackStack()
                    if (thenHabit && id == 0L) nav.navigate(Routes.habitEdit(goalId = goalId))
                }
            },
            Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
            enabled = goal.title.isNotBlank(),
        )
    }
    when (dialog) {
        "date" -> DayPickerDialog(goal.targetEpochDay ?: (Dates.today() + 90), { goal = goal.copy(targetEpochDay = it) }, { dialog = null })
        "delete" -> ConfirmDialog(tr("Delete goal?"), tr("Only goals without habits can be deleted. Archive it instead to keep its history."), tr("Delete"), {
            scope.launch {
                if (app.habits.deleteGoalIfEmpty(goal)) nav.popBackStack()
                else snackbar?.show(tr("Move or delete this goal's habits first"))
            }
        }, { dialog = null })
    }
}
