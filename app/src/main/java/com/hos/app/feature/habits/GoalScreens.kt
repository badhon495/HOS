package com.hos.app.feature.habits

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
        ScreenHeader("Life goals", subtitle = "Why your habits exist", onBack = { nav.popBackStack() }) {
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
                HosCard(Modifier.padding(bottom = 10.dp), onClick = { nav.navigate(Routes.goalEdit(g.id)) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(g.emoji, paletteColor(g.color), 44.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(g.title + if (g.isArchived) " (archived)" else "", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = c.text)
                            if (g.why.isNotBlank()) Text(g.why, fontSize = 13.sp, color = c.dim, maxLines = 2)
                            Text(
                                listOfNotNull(
                                    "${hs.size} habits", "$tasks open tasks",
                                    g.targetEpochDay?.let { "by ${Dates.shortDate(it)}" },
                                ).joinToString(" · "),
                                fontSize = 12.sp, color = c.faint, modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        ProgressRing(avg.toFloat(), size = 46.dp, color = paletteColor(g.color), label = "Average strength ${(avg * 100).toInt()}%") {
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
        ScreenHeader(if (id == 0L) "New life goal" else "Edit goal", onBack = { nav.popBackStack() }) {
            if (id != 0L) IconAction(HosIcons.Trash, "Delete", { dialog = "delete" }, tint = c.terra)
        }
        if (!loaded) return@Column
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            if (thenHabit) {
                Text("Habits live under a life goal. Name what you're working toward first.", color = c.dim, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
            }
            HosTextField(goal.title, { goal = goal.copy(title = it) }, "Goal, e.g. Be healthy and strong")
            HosTextField(goal.why, { goal = goal.copy(why = it) }, "Why does it matter?", singleLine = false)
            SectionTitle("Icon")
            IconPicker(goal.emoji) { goal = goal.copy(emoji = it) }
            SectionTitle("Colour")
            ColorPicker(goal.color) { goal = goal.copy(color = it) }
            SectionTitle("Target date")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { ValueRow("By", goal.targetEpochDay?.let { Dates.shortDate(it) } ?: "No deadline", { dialog = "date" }, HosIcons.Calendar) }
                if (goal.targetEpochDay != null) HosChip("Clear", false, { goal = goal.copy(targetEpochDay = null) })
            }
            if (id != 0L) SwitchRow("Archived", goal.isArchived, { goal = goal.copy(isArchived = it) })
            Spacer(Modifier.height(24.dp))
        }
        PillButton(
            if (thenHabit && id == 0L) "Save & add a habit" else "Save",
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
        "delete" -> ConfirmDialog("Delete goal?", "Only goals without habits can be deleted. Archive it instead to keep its history.", "Delete", {
            scope.launch {
                if (app.habits.deleteGoalIfEmpty(goal)) nav.popBackStack()
                else snackbar?.show("Move or delete this goal's habits first")
            }
        }, { dialog = null })
    }
}
