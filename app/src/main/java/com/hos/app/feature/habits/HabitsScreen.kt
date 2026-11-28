package com.hos.app.feature.habits

import com.hos.app.core.i18n.tr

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
import com.hos.app.core.habits.observeStats
import com.hos.app.core.time.Dates
import com.hos.app.ui.ChoiceDialog
import com.hos.app.ui.EmptyState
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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class HabitSort(val label: String) { PRIORITY(tr("Priority")), NAME(tr("Name")), SCORE(tr("Strength")), STATUS(tr("Not done first")) }

@Immutable
data class HabitsUiState(
    val isLoaded: Boolean = false,
    val settings: AppSettings = AppSettings(),
    val goals: List<LifeGoal> = emptyList(),
    val habits: List<HabitStats> = emptyList(),
    val goalFilter: Long? = null,
    val sort: HabitSort = HabitSort.PRIORITY,
    val showArchived: Boolean = false,
)

private data class HabitsFilter(val goal: Long? = null, val sort: HabitSort = HabitSort.PRIORITY, val archived: Boolean = false)

class HabitsViewModel(private val app: HosApplication) : ViewModel() {
    val today = Dates.today()
    private val filter = MutableStateFlow(HabitsFilter())
    private val dao = app.database.habitDao()

    val state = combine(app.prefs.settings, dao.observeGoals(), dao.observeStats(today, includeArchived = true), filter) { s, goals, all, f ->
        val list = all.filter { it.habit.isArchived == f.archived && (f.goal == null || it.habit.goalId == f.goal) }
        val sorted = when (f.sort) {
            HabitSort.PRIORITY -> list.sortedWith(compareBy({ it.habit.priority }, { it.habit.position }))
            HabitSort.NAME -> list.sortedBy { it.habit.name.lowercase() }
            HabitSort.SCORE -> list.sortedByDescending { it.scoreToday }
            HabitSort.STATUS -> list.sortedWith(compareBy({ it.doneToday || !it.dueToday }, { it.habit.priority }))
        }
        HabitsUiState(true, s, goals.filter { !it.isArchived }, sorted, f.goal, f.sort, f.archived)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HabitsUiState())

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
    val days = remember(vm.today) { (DAYS_SHOWN - 1 downTo 0).map { vm.today - it } }

    fun newHabit() {
        if (s.goals.isEmpty()) nav.navigate(Routes.goalEdit(thenHabit = true))
        else nav.navigate(Routes.habitEdit(goalId = s.goalFilter ?: 0))
    }

    Column(Modifier.fillMaxSize().background(c.bg)) {
        ScreenHeader(tr("Habits"), subtitle = if (s.showArchived) tr("Archived") else tr("{0} of {1} done today", s.habits.count { it.doneToday }, s.habits.count { it.dueToday })) {
            IconAction(HosIcons.Target, "Life goals") { nav.navigate(Routes.GOALS) }
            IconAction(HosIcons.Chart, tr("Sort")) { sortDialog = true }
            IconAction(HosIcons.Plus, tr("New habit")) { newHabit() }
        }
        if (s.goals.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
                item(key = "all") { HosChip(tr("All"), s.goalFilter == null, { vm.setGoal(null) }) }
                items(s.goals, key = { it.id }) { g -> HosChip(g.title, s.goalFilter == g.id, { vm.setGoal(g.id) }, color = paletteColor(g.color), icon = g.emoji) }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize().revealWhenLoaded(s.isLoaded),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        ) {
            if (s.goals.isEmpty() && !s.showArchived) {
                item(key = "noGoals") {
                    EmptyState(
                        "target", tr("Start with a life goal"),
                        tr("Every habit serves a goal — health, family, career, faith. Create one, then add the habits that move you toward it."),
                        action = "Create life goal", onAction = { nav.navigate(Routes.goalEdit(thenHabit = true)) },
                    )
                }
            } else if (s.habits.isEmpty()) {
                item(key = "noHabits") {
                    EmptyState("growth", if (s.showArchived) tr("No archived habits") else tr("No habits here yet"), tr("Small, repeatable actions add up."),
                        action = if (s.showArchived) null else tr("New habit"), onAction = ::newHabit)
                }
            } else {
                item(key = "dayHeader") {
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp, end = 14.dp), horizontalArrangement = Arrangement.End) {
                        days.forEach { d ->
                            Text(
                                if (d == vm.today) tr("Today") else Dates.weekdayLetter(d) + "\n" + Dates.date(d).dayOfMonth,
                                fontSize = 10.sp, lineHeight = 12.sp, color = if (d == vm.today) c.text else c.faint, textAlign = TextAlign.Center,
                                fontWeight = if (d == vm.today) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.width(38.dp),
                            )
                        }
                    }
                }
            }
            items(s.habits, key = { it.habit.id }) { st ->
                val goal = s.goals.firstOrNull { it.id == st.habit.goalId }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(ListRowShape).background(c.card)
                        .clickable { nav.navigate(Routes.habitDetail(st.habit.id)) }.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                ) {
                    ProgressRing(st.scoreToday.toFloat(), size = 34.dp, stroke = 4.dp, color = paletteColor(st.habit.color), label = tr("Strength {0}%", (st.scoreToday * 100).toInt()))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(st.habit.name, fontSize = 15.sp, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        HabitMeta(listOfNotNull(HabitMath.frequencyLabel(st.habit.freqNum, st.habit.freqDen), st.currentStreak.takeIf { it > 1 }?.let { tr("{0}-day streak", it) }).joinToString(" · "))
                    }
                    days.forEach { d ->
                        Box(Modifier.width(38.dp), contentAlignment = Alignment.Center) {
                            CheckCell(st, d, onToggle = { vm.toggle(st.habit.id, d) }, onOpenEntry = { entry = st to d }, size = 32.dp)
                        }
                    }
                }
            }
            item(key = "archivedToggle") {
                Text(
                    if (s.showArchived) tr("Show active habits") else tr("Show archived"),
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
        ChoiceDialog(tr("Sort habits"), HabitSort.entries.map { it.label }, s.sort.ordinal, { vm.setSort(HabitSort.entries[it]) }, { sortDialog = false })
    }
}
