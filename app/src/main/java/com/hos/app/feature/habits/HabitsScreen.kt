package com.hos.app.feature.habits

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import com.hos.app.core.database.LifeGoal
import com.hos.app.core.datastore.AppSettings
import com.hos.app.core.habits.HabitMath
import com.hos.app.core.habits.HabitStats
import com.hos.app.core.habits.sharedStats
import com.hos.app.core.time.Dates
import com.hos.app.ui.ChoiceDialog
import com.hos.app.ui.EmptyState
import com.hos.app.ui.appIcon
import com.hos.app.ui.HosChip
import com.hos.app.ui.HosIcons
import com.hos.app.ui.IconAction
import com.hos.app.ui.ProgressRing
import com.hos.app.ui.ScreenHeader
import com.hos.app.ui.paletteColor
import com.hos.app.ui.revealWhenLoaded
import com.hos.app.ui.theme.HosTheme
import com.hos.app.ui.theme.ListRowShape
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class HabitSort(val label: String) { PRIORITY("Priority"), NAME("Name"), SCORE("Strength"), STATUS("Not done first") }

@Immutable
data class HabitsUiState(
    val isLoaded: Boolean = false,
    val settings: AppSettings = AppSettings(),
    val goals: List<LifeGoal> = emptyList(),
    val habits: List<HabitStats> = emptyList(),
    val goalFilter: Long? = null,
    val sort: HabitSort = HabitSort.PRIORITY,
    val showArchived: Boolean = false,
    val hasArchived: Boolean = false,
)

private data class HabitsFilter(val goal: Long? = null, val sort: HabitSort = HabitSort.PRIORITY, val archived: Boolean = false)

class HabitsViewModel(private val app: HosApplication) : ViewModel() {
    val today = Dates.today()
    private val filter = MutableStateFlow(HabitsFilter())
    private val dao = app.database.habitDao()

    val state = combine(app.prefs.settings, dao.observeGoals(), dao.sharedStats(today, includeArchived = true), filter) { s, goals, all, f ->
        val list = all.filter { it.habit.isArchived == f.archived && (f.goal == null || it.habit.goalId == f.goal) }
        val sorted = when (f.sort) {
            HabitSort.PRIORITY -> list.sortedWith(compareBy({ it.habit.priority }, { it.habit.position }))
            HabitSort.NAME -> list.sortedBy { it.habit.name.lowercase() }
            HabitSort.SCORE -> list.sortedByDescending { it.scoreToday }
            HabitSort.STATUS -> list.sortedWith(compareBy({ it.doneToday || !it.dueToday }, { it.habit.priority }))
        }
        HabitsUiState(true, s, goals.filter { !it.isArchived }, sorted, f.goal, f.sort, f.archived, all.any { it.habit.isArchived })
    }.flowOn(kotlinx.coroutines.Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HabitsUiState())

    fun setGoal(id: Long?) { filter.value = filter.value.copy(goal = id) }
    fun setSort(s: HabitSort) { filter.value = filter.value.copy(sort = s) }
    fun toggleArchived() { filter.value = filter.value.copy(archived = !filter.value.archived) }
    fun toggle(habitId: Long, day: Long) = app.applicationScope.launch { app.habits.toggle(habitId, day) }
    fun setEntry(habitId: Long, day: Long, v: Int, n: String) = app.applicationScope.launch { app.habits.setEntry(habitId, day, v, n) }
}

private const val DAYS_SHOWN = 5

@Composable
fun HabitsScreen(app: HosApplication, nav: NavController) {
    val vm: HabitsViewModel = viewModel { HabitsViewModel(app) }
    val s by vm.state.collectAsStateWithLifecycle()
    val c = HosTheme.colors
    var entry by remember { mutableStateOf<Pair<HabitStats, Long>?>(null) }
    var sortDialog by remember { mutableStateOf(false) }
    var nowOnly by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val partNow = remember { currentPartOfDay() }
    val days = remember(vm.today) { (DAYS_SHOWN - 1 downTo 0).map { vm.today - it } }

    fun newHabit() {
        if (s.goals.isEmpty()) nav.navigate(Routes.goalEdit(thenHabit = true))
        else nav.navigate(Routes.habitEdit(goalId = s.goalFilter ?: 0))
    }

    Column(Modifier.fillMaxSize().background(c.bg)) {
        ScreenHeader("Habits", subtitle = if (s.showArchived) "Archived" else "${s.habits.count { it.doneToday }} of ${s.habits.count { it.dueToday }} done today") {
            IconAction(appIcon("growth"), "Quit trackers & challenges") { nav.navigate(Routes.GROWTH) }
            IconAction(HosIcons.Target, "Life goals") { nav.navigate(Routes.GOALS) }
            IconAction(HosIcons.Sort, "Sort") { sortDialog = true }
            IconAction(HosIcons.Plus, "New habit") { newHabit() }
        }
        if (s.goals.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
                if (!s.showArchived) item(key = "now") {
                    HosChip("Now · ${timeOfDayNames[partNow]}", nowOnly, { nowOnly = !nowOnly }, chipSize, icon = "clock")
                }
                item(key = "all") { HosChip("All", s.goalFilter == null, { vm.setGoal(null) }, chipSize) }
                items(s.goals, key = { it.id }) { g -> HosChip(g.title, s.goalFilter == g.id, { vm.setGoal(g.id) }, chipSize, color = paletteColor(g.color), icon = g.emoji) }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize().revealWhenLoaded(s.isLoaded),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        ) {
            if (s.goals.isEmpty() && !s.showArchived) {
                item(key = "noGoals") {
                    EmptyState(
                        "target", "Start with a life goal",
                        "Every habit serves a goal — health, family, career, faith. Create one, then add the habits that move you toward it.",
                        action = "Create life goal", onAction = { nav.navigate(Routes.goalEdit(thenHabit = true)) },
                    )
                }
            } else if (s.habits.isEmpty()) {
                item(key = "noHabits") {
                    EmptyState("growth", if (s.showArchived) "No archived habits" else "No habits here yet", "Small, repeatable actions add up.",
                        action = if (s.showArchived) null else "New habit", onAction = ::newHabit)
                }
            } else {
                item(key = "dayHeader") {
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp, end = 14.dp), horizontalArrangement = Arrangement.End) {
                        days.forEach { d ->
                            Text(
                                if (d == vm.today) "Today" else Dates.weekdayLetter(d) + "\n" + Dates.date(d).dayOfMonth,
                                fontSize = com.hos.app.ui.cappedSp(10f), lineHeight = com.hos.app.ui.cappedSp(12f), maxLines = 2, softWrap = false, color = if (d == vm.today) c.text else c.faint, textAlign = TextAlign.Center,
                                fontWeight = if (d == vm.today) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.width(38.dp),
                            )
                        }
                    }
                }
            }
            // "Now": what fits this part of the day and is still to do. Otherwise grouped by time of day once any habit has one.
            val shown = if (nowOnly) s.habits.filter { (it.habit.timeOfDay == partNow || it.habit.timeOfDay == com.hos.app.core.database.TimeOfDay.ANY) && it.dueToday && !it.doneToday } else s.habits
            if (nowOnly && shown.isEmpty() && s.habits.isNotEmpty()) item(key = "nowEmpty") {
                Text("Nothing left for this ${timeOfDayNames[partNow].lowercase()}.", fontSize = 14.sp, color = c.dim, modifier = Modifier.padding(16.dp))
            }
            val grouped = !nowOnly && s.habits.any { it.habit.timeOfDay != com.hos.app.core.database.TimeOfDay.ANY }
            val groups = if (grouped) listOf(1, 2, 3, 4, 0).map { part -> part to shown.filter { it.habit.timeOfDay == part } }.filter { it.second.isNotEmpty() } else listOf(-1 to shown)
            groups.forEach { (part, list) ->
            if (part >= 0) item(key = "part$part", contentType = "header") {
                Text(if (part == 0) "Any time" else timeOfDayNames[part], fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c.dim,
                    modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 4.dp))
            }
            items(list, key = { it.habit.id }, contentType = { "habit" }) { st ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(ListRowShape).background(c.card)
                        .clickable { nav.navigate(Routes.habitDetail(st.habit.id)) }.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                ) {
                    ProgressRing(st.scoreToday.toFloat(), size = 34.dp, stroke = 4.dp, color = paletteColor(st.habit.color), label = "Strength ${(st.scoreToday * 100).toInt()}%")
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(st.habit.name, fontSize = 15.sp, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        HabitMeta(listOfNotNull(
                            HabitMath.frequencyLabel(st.habit),
                            st.currentStreak.takeIf { it > 1 }?.let { "$it-day streak" },
                            st.habit.freezes.takeIf { it > 0 }?.let { "❄ $it" },
                        ).joinToString(" · "))
                    }
                    days.forEach { d ->
                        Box(Modifier.width(38.dp), contentAlignment = Alignment.Center) {
                            CheckCell(st, d, onToggle = { vm.toggle(st.habit.id, d) }, onOpenEntry = { entry = st to d }, size = 32.dp)
                        }
                    }
                }
            }
            }
            if (s.hasArchived || s.showArchived) item(key = "archivedToggle") {
                Text(
                    if (s.showArchived) "Show active habits" else "Show archived",
                    color = c.sage, fontSize = 13.sp,
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp).clip(ListRowShape).clickable { vm.toggleArchived() }.padding(12.dp),
                    textAlign = TextAlign.Center,
                )
            }
        }
    }

    entry?.let { (st, d) ->
        EntryDialog(st, d, s.settings.skipEnabled, onSave = { v, n -> vm.setEntry(st.habit.id, d, v, n) }, onDismiss = { entry = null })
    }
    if (sortDialog) {
        ChoiceDialog("Sort habits", HabitSort.entries.map { it.label }, s.sort.ordinal, { vm.setSort(HabitSort.entries[it]) }, { sortDialog = false })
    }
}

// One width for the filter chips so the row reads as a set; longer labels still grow.
private val chipSize = Modifier.widthIn(min = 112.dp)

private val timeOfDayNames = listOf("Any time", "Morning", "Afternoon", "Evening", "Night")

/** Night 9 pm to 5 am, morning until noon, afternoon until 5 pm, evening until 9 pm. */
private fun currentPartOfDay(): Int = java.time.LocalTime.now().hour.let { h ->
    when { h < 5 || h >= 21 -> com.hos.app.core.database.TimeOfDay.NIGHT; h < 12 -> com.hos.app.core.database.TimeOfDay.MORNING; h < 17 -> com.hos.app.core.database.TimeOfDay.AFTERNOON; else -> com.hos.app.core.database.TimeOfDay.EVENING }
}
