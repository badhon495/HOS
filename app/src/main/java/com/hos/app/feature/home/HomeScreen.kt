package com.hos.app.feature.home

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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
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
import com.hos.app.core.database.TaskRow
import com.hos.app.core.database.TxnRow
import com.hos.app.core.database.TxnType
import com.hos.app.core.datastore.AppSettings
import com.hos.app.core.habits.HabitStats
import com.hos.app.core.habits.observeStats
import com.hos.app.core.time.Dates
import com.hos.app.feature.habits.CheckCell
import com.hos.app.feature.habits.EntryDialog
import com.hos.app.feature.tasks.TaskCheckbox
import com.hos.app.ui.EmojiBadge
import com.hos.app.ui.EmptyState
import com.hos.app.ui.HosCard
import com.hos.app.ui.HosIcons
import com.hos.app.ui.LocalSnackbar
import com.hos.app.ui.PillButton
import com.hos.app.ui.PillStyle
import com.hos.app.ui.ProgressRing
import com.hos.app.ui.SectionTitle
import com.hos.app.ui.money
import com.hos.app.ui.paletteColor
import com.hos.app.ui.revealWhenLoaded
import com.hos.app.ui.theme.DisplayNumberStyle
import com.hos.app.ui.theme.HosTheme
import com.hos.app.ui.theme.ListRowShape
import java.time.LocalDate
import kotlin.math.roundToLong
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
data class HomeUiState(
    val isLoaded: Boolean = false,
    val settings: AppSettings = AppSettings(),
    val totalMinor: Long = 0,
    val monthIncome: Long = 0,
    val monthExpense: Long = 0,
    val recent: List<TxnRow> = emptyList(),
    val tasksDone: Int = 0,
    val tasksLeft: Int = 0,
    val topTasks: List<TaskRow> = emptyList(),
    val habitsDone: Int = 0,
    val habitsDue: Int = 0,
    val avgScore: Double = 0.0,
    val bestStreak: Int = 0,
    val topHabits: List<HabitStats> = emptyList(),
    val hasHabits: Boolean = false,
)

private data class MoneyPart(val total: Long, val income: Long, val expense: Long, val recent: List<TxnRow>)
private data class TaskPart(val done: Int, val left: Int, val top: List<TaskRow>)

class HomeViewModel(private val app: HosApplication) : ViewModel() {
    // shortcut: "today" is fixed when the VM is created; reopening the tab after midnight refreshes it.
    val today = Dates.today()
    private val monthStart = Dates.startOfDay(LocalDate.now().withDayOfMonth(1).toEpochDay())
    private val money = app.database.moneyDao()
    private val tasks = app.database.taskDao()

    private val moneyFlow = combine(
        money.observeWalletBalances(),
        money.observeBetween(monthStart, Long.MAX_VALUE),
        money.observeRecent(3),
    ) { wallets, month, recent ->
        val total = wallets.filter { !it.wallet.isHidden && !it.wallet.isArchived }.sumOf { (it.balance * it.wallet.rateToMain).roundToLong() }
        val inc = month.filter { it.txn.type == TxnType.INCOME }.sumOf { (it.txn.amountMinor * it.walletRate).roundToLong() }
        val exp = month.filter { it.txn.type == TxnType.EXPENSE }.sumOf { (it.txn.amountMinor * it.walletRate).roundToLong() }
        MoneyPart(total, inc, exp, recent)
    }

    private val taskFlow = combine(
        tasks.observeDoneToday(Dates.startOfDay(today), Dates.startOfDay(today + 1)),
        tasks.observeLeftToday(today),
        tasks.observeTopToday(today, 5),
    ) { done, left, top -> TaskPart(done, left, top) }

    val state = combine(app.prefs.settings, moneyFlow, taskFlow, app.database.habitDao().observeStats(today)) { s, m, t, habits ->
        val due = habits.filter { it.dueToday }
        HomeUiState(
            isLoaded = true, settings = s,
            totalMinor = m.total, monthIncome = m.income, monthExpense = m.expense, recent = m.recent,
            tasksDone = t.done, tasksLeft = t.left, topTasks = t.top,
            habitsDone = due.count { it.doneToday }, habitsDue = due.size,
            avgScore = if (habits.isEmpty()) 0.0 else habits.sumOf { it.scoreToday } / habits.size,
            bestStreak = habits.maxOfOrNull { it.currentStreak } ?: 0,
            topHabits = due.sortedWith(compareBy({ it.doneToday }, { it.habit.priority }, { it.habit.position })).take(5),
            hasHabits = habits.isNotEmpty(),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HomeUiState())

    fun toggleHabit(id: Long) = app.applicationScope.launch { app.habits.toggle(id, today) }
    fun setEntry(id: Long, value: Int, notes: String) = app.applicationScope.launch { app.habits.setEntry(id, today, value, notes) }
    fun complete(row: TaskRow, onUndo: (() -> Unit) -> Unit) = app.applicationScope.launch {
        val spawned = app.tasks.complete(row.task)
        onUndo {
            app.applicationScope.launch {
                app.tasks.uncomplete(row.task)
                spawned?.let { id -> app.database.taskDao().task(id)?.let { app.tasks.delete(it) } }
            }
        }
    }
}

@Composable
fun HomeScreen(app: HosApplication, nav: NavController) {
    val vm: HomeViewModel = viewModel { HomeViewModel(app) }
    val s by vm.state.collectAsStateWithLifecycle()
    val c = HosTheme.colors
    val snackbar = LocalSnackbar.current
    var entryFor by remember { mutableStateOf<HabitStats?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(c.bg).revealWhenLoaded(s.isLoaded),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
    ) {
        item(key = "header") {
            Column(Modifier.padding(top = 8.dp)) {
                com.hos.app.ui.ScreenHeader(title = greeting(), subtitle = Dates.relativeDay(vm.today) + " · " + LocalDate.now().let { "${it.dayOfMonth} ${it.month.name.lowercase().replaceFirstChar(Char::uppercase)}" })
            }
        }

        // 1. Money
        item(key = "money") {
            HosCard(Modifier.padding(top = 8.dp)) {
                Text("Balance", fontSize = 13.sp, color = c.dim)
                Text(s.settings.money(s.totalMinor), style = DisplayNumberStyle, color = c.text, maxLines = 1)
                Row(Modifier.padding(top = 2.dp)) {
                    Text("This month  ", fontSize = 12.sp, color = c.faint)
                    Text("+" + s.settings.money(s.monthIncome), fontSize = 12.sp, color = c.sage, fontWeight = FontWeight.SemiBold)
                    Text("  ", fontSize = 12.sp)
                    Text("−" + s.settings.money(s.monthExpense), fontSize = 12.sp, color = c.terra, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton("Add", { nav.navigate(Routes.txn(type = TxnType.INCOME)) }, Modifier.weight(1f), PillStyle.TONAL, HosIcons.Plus)
                    PillButton("Spend", { nav.navigate(Routes.txn(type = TxnType.EXPENSE)) }, Modifier.weight(1f), PillStyle.TERRA, HosIcons.Minus)
                }
                if (s.recent.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    s.recent.forEach { row -> TxnLine(row, s.settings) { nav.navigate(Routes.txn(id = row.txn.id)) } }
                }
                Text(
                    "See all", fontSize = 13.sp, color = c.sage, fontWeight = FontWeight.Medium,
                    modifier = Modifier.align(Alignment.End).clip(ListRowShape).clickable(role = Role.Button) { nav.navigate(Routes.BUDGET) { launchSingleTop = true } }.padding(8.dp),
                )
            }
        }

        // 2. Task progress
        item(key = "taskStat") {
            val total = s.tasksDone + s.tasksLeft
            HosCard(Modifier.padding(top = 12.dp), onClick = { nav.navigate(Routes.TASKS) { launchSingleTop = true } }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ProgressRing(if (total == 0) 0f else s.tasksDone / total.toFloat(), size = 52.dp, label = "${s.tasksDone} of $total tasks done") {
                        Text("${s.tasksDone}", fontWeight = FontWeight.SemiBold, color = c.text)
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Tasks today", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.text)
                        Text("${s.tasksDone} done · ${s.tasksLeft} left", fontSize = 13.sp, color = c.dim)
                    }
                    Icon(HosIcons.ChevronRight, null, tint = c.faint)
                }
            }
        }

        // 3. Top 5 tasks
        item(key = "taskTitle") { SectionTitle("Top tasks", action = "New", onAction = { nav.navigate(Routes.taskEdit()) }) }
        if (s.topTasks.isEmpty()) {
            item(key = "taskEmpty") { Text("Nothing due today. Enjoy it.", color = c.faint, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)) }
        }
        s.topTasks.forEach { row ->
            item(key = "task-${row.task.id}") {
                HomeTaskRow(row, vm.today,
                    onCheck = { vm.complete(row) { undo -> snackbar?.show("Task completed", "Undo", undo) } },
                    onOpen = { nav.navigate(Routes.taskEdit(row.task.id)) })
            }
        }

        // 4. Habit stats
        item(key = "habitStat") {
            HosCard(Modifier.padding(top = 18.dp), onClick = { nav.navigate(Routes.HABITS) { launchSingleTop = true } }) {
                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Stat("${s.habitsDone}/${s.habitsDue}", "done today")
                    Stat("${(s.avgScore * 100).toInt()}%", "avg strength")
                    Stat("${s.bestStreak}", "best streak")
                }
            }
        }

        // 5. Top 5 habits
        item(key = "habitTitle") { SectionTitle("Today's habits", action = "All", onAction = { nav.navigate(Routes.HABITS) { launchSingleTop = true } }) }
        if (!s.hasHabits) {
            item(key = "habitEmpty") {
                EmptyState("🌱", "No habits yet", "Habits live under a life goal. Start with what matters to you.", action = "Create a goal",
                    onAction = { nav.navigate(Routes.goalEdit(thenHabit = true)) })
            }
        }
        s.topHabits.forEach { st ->
            item(key = "habit-${st.habit.id}") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(ListRowShape).background(c.card)
                        .clickable { nav.navigate(Routes.habitDetail(st.habit.id)) }.padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    ProgressRing(st.scoreToday.toFloat(), size = 30.dp, stroke = 4.dp, color = paletteColor(st.habit.color), label = "Strength ${(st.scoreToday * 100).toInt()}%")
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(st.habit.name, fontSize = 15.sp, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (st.currentStreak > 1) Text("${st.currentStreak} day streak", fontSize = 12.sp, color = c.faint)
                    }
                    CheckCell(st, vm.today, onToggle = { vm.toggleHabit(st.habit.id) }, onOpenEntry = { entryFor = st }, size = 40.dp)
                }
            }
        }
    }

    entryFor?.let { st ->
        EntryDialog(st, vm.today, s.settings.skipEnabled, onSave = { v, n -> vm.setEntry(st.habit.id, v, n) }, onDismiss = { entryFor = null })
    }
}

private fun greeting(): String = when (java.time.LocalTime.now().hour) {
    in 5..11 -> "Good morning"
    in 12..16 -> "Good afternoon"
    else -> "Good evening"
}

@Composable
private fun Stat(value: String, label: String) {
    val c = HosTheme.colors
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = c.text)
        Text(label, fontSize = 12.sp, color = c.dim)
    }
}

@Composable
fun TxnLine(row: TxnRow, settings: AppSettings, onClick: () -> Unit) {
    val c = HosTheme.colors
    val t = row.txn
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clip(ListRowShape).clickable(onClick = onClick).padding(vertical = 8.dp, horizontal = 2.dp),
    ) {
        EmojiBadge(if (t.type == TxnType.TRANSFER) "🔁" else row.catEmoji ?: "💸", paletteColor(row.catColor ?: 10), size = 36.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(t.title.ifBlank { if (t.type == TxnType.TRANSFER) "Transfer" else row.catName ?: "Uncategorised" }, fontSize = 14.sp, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                (if (t.type == TxnType.TRANSFER) "${row.walletName} → ${row.toWalletName}" else row.walletName) + " · " + Dates.relativeDay(Dates.dayOf(t.epochMillis)),
                fontSize = 12.sp, color = c.faint, maxLines = 1,
            )
        }
        val signed = when (t.type) { TxnType.INCOME -> t.amountMinor; TxnType.EXPENSE -> -t.amountMinor; else -> 0L }
        Text(
            if (t.type == TxnType.TRANSFER) settings.money(t.amountMinor) else settings.money(signed, signed = true),
            fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            color = when (t.type) { TxnType.INCOME -> c.sage; TxnType.EXPENSE -> c.terra; else -> c.dim },
        )
    }
}

@Composable
private fun HomeTaskRow(row: TaskRow, today: Long, onCheck: () -> Unit, onOpen: () -> Unit) {
    val c = HosTheme.colors
    val t = row.task
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(ListRowShape).background(c.card).clickable(onClick = onOpen).padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        TaskCheckbox(t.priority, false, onCheck)
        Spacer(Modifier.width(6.dp))
        Column(Modifier.weight(1f)) {
            Text(t.title, fontSize = 15.sp, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val meta = listOfNotNull(
                t.dueEpochDay?.takeIf { it < today }?.let { "Overdue" },
                t.dueMinute?.let { Dates.time(it) },
                row.habitName,
            ).joinToString(" · ")
            if (meta.isNotEmpty()) Text(meta, fontSize = 12.sp, color = if (t.dueEpochDay != null && t.dueEpochDay < today) c.terra else c.faint, maxLines = 1)
        }
        Box(Modifier.size(8.dp).clip(CircleShape))
    }
}
