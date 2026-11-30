package com.hos.app.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.hos.app.core.database.WalletKind
import com.hos.app.core.database.totalOf
import com.hos.app.core.datastore.AppSettings
import com.hos.app.core.datastore.Feature
import com.hos.app.core.datastore.Keys
import com.hos.app.core.money.Money
import com.hos.app.ui.IconAction
import com.hos.app.core.habits.HabitStats
import com.hos.app.core.habits.sharedStats
import com.hos.app.core.time.Dates
import com.hos.app.feature.habits.CheckCell
import com.hos.app.feature.habits.EntryDialog
import com.hos.app.feature.tasks.TaskCheckbox
import com.hos.app.ui.IconBadge
import com.hos.app.ui.EmptyState
import com.hos.app.ui.HosChip
import androidx.compose.foundation.lazy.LazyRow
import com.hos.app.ui.HosIcons
import com.hos.app.ui.LocalSnackbar
import com.hos.app.ui.ProgressRing
import com.hos.app.ui.headingSemantics
import com.hos.app.ui.SectionTitle
import com.hos.app.ui.money
import com.hos.app.ui.paletteColor
import com.hos.app.ui.revealWhenLoaded
import com.hos.app.ui.theme.DisplayNumberStyle
import com.hos.app.ui.theme.CardShape
import com.hos.app.ui.theme.HosTheme
import com.hos.app.ui.theme.ListRowShape
import java.time.LocalDate
import java.time.format.TextStyle
import kotlin.math.roundToLong
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
data class HomeUiState(
    val isLoaded: Boolean = false,
    val settings: AppSettings = AppSettings(),
    val totalMinor: Long = 0,
    val savingsMinor: Long = 0,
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

private data class MoneyPart(val total: Long, val savings: Long, val income: Long, val expense: Long, val recent: List<TxnRow>)
private data class TaskPart(val done: Int, val left: Int, val top: List<TaskRow>)

class HomeViewModel(private val app: HosApplication) : ViewModel() {
    // shortcut: "today" is fixed when the VM is created; reopening the tab after midnight refreshes it.
    val today = Dates.today()
    private val money = app.database.moneyDao()
    private val tasks = app.database.taskDao()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val moneyFlow = combine(
        money.observeWalletBalances(),
        app.prefs.settings.map { it.monthStartDay }.distinctUntilChanged().flatMapLatest { sd ->
            money.observeTotals(Dates.startOfDay(com.hos.app.core.money.MoneyPeriod.start(com.hos.app.core.money.MoneyPeriod.monthOf(today, sd), sd)), Long.MAX_VALUE)
        },
        money.observeRecent(3),
    ) { wallets, month, recent ->
        MoneyPart(wallets.totalOf(WalletKind.LIQUID), wallets.totalOf(WalletKind.SAVINGS), month.income, month.expense, recent)
    }

    private val taskFlow = combine(
        tasks.observeDoneToday(Dates.startOfDay(today), Dates.startOfDay(today + 1)),
        tasks.observeLeftToday(today),
        tasks.observeTopToday(today, 5),
    ) { done, left, top -> TaskPart(done, left, top) }

    val state = combine(app.prefs.settings, moneyFlow, taskFlow, app.database.habitDao().sharedStats(today)) { s, m, t, habits ->
        val due = habits.filter { it.dueToday }
        HomeUiState(
            isLoaded = true, settings = s,
            totalMinor = m.total, savingsMinor = m.savings, monthIncome = m.income, monthExpense = m.expense, recent = m.recent,
            tasksDone = t.done, tasksLeft = t.left, topTasks = t.top,
            habitsDone = due.count { it.doneToday }, habitsDue = due.size,
            avgScore = if (habits.isEmpty()) 0.0 else habits.sumOf { it.scoreToday } / habits.size,
            bestStreak = habits.maxOfOrNull { it.currentStreak } ?: 0,
            topHabits = due.sortedWith(compareBy({ it.doneToday }, { it.habit.priority }, { it.habit.position })).take(5),
            hasHabits = habits.isNotEmpty(),
        )
    }.flowOn(kotlinx.coroutines.Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HomeUiState())

    fun toggleHideBalance(hide: Boolean) = app.applicationScope.launch { app.prefs.set(Keys.hideBalance, hide) }
    private var backingUp = false
    fun backupNow(onResult: (String) -> Unit) {
        if (backingUp) return
        backingUp = true
        app.applicationScope.launch {
            runCatching { app.runAutoBackup() }
                .onSuccess { app.prefs.set(Keys.lastBackupAt, System.currentTimeMillis()); onResult("Backup saved") }
                .onFailure { onResult("Backup failed: ${it.message ?: "folder not available"}") }
            backingUp = false
        }
    }
    fun setBackupFolder(uri: android.net.Uri) {
        app.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        app.applicationScope.launch { app.prefs.set(Keys.backupTreeUri, uri.toString()); app.prefs.set(Keys.autoBackup, true) }
    }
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

    // Plain Column, not LazyColumn: Home is ~10 bounded cards, and a lazy list rebuilt (and re-queried) each card on every scroll back into view.
    Column(
        modifier = Modifier.fillMaxSize().background(c.bg).statusBarsPadding().revealWhenLoaded(s.isLoaded) // content scrolls under bg, not the clock
            .verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
    ) {
        // 1. The day: date + one bar for everything scheduled today
        androidx.compose.runtime.key("day") { DayHeader(vm.today, s, vm::setBackupFolder) { vm.backupNow { msg -> snackbar?.show(msg) } } }
        if (s.settings.focusTaskId != 0L) androidx.compose.runtime.key("focus") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 16.dp).fillMaxWidth().clip(ListRowShape).background(c.sageSoft)
                    .clickable(onClickLabel = "Open focus timer") { nav.navigate(Routes.focus(s.settings.focusTaskId)) }.padding(14.dp),
            ) {
                Text("Focus timer running", fontSize = 14.sp, color = c.text, modifier = Modifier.weight(1f))
                Text("Open", fontSize = 14.sp, color = c.sage, fontWeight = FontWeight.SemiBold)
            }
        }
        HomeCard.visible(s.settings).forEach { card ->
            when (card) {
                HomeCard.SHORTCUTS -> {
                    androidx.compose.runtime.key("quick") {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(top = 16.dp)) {
                            // Evenings plan tomorrow; until 3 pm, plan the day itself.
                            val evening = java.time.LocalTime.now().hour >= 15
                            if (s.settings.on(Feature.PLAN)) item { HosChip(if (evening) "Plan tomorrow" else "Plan today", false, { nav.navigate(Routes.plan(if (evening) vm.today + 1 else vm.today)) }, icon = "list") }
                            item { HosChip("Search", false, { nav.navigate(Routes.SEARCH) }) }
                            item { HosChip("Week review", false, { nav.navigate(Routes.review()) }, icon = "star") }
                            item { HosChip("Year in review", false, { nav.navigate(Routes.review(LocalDate.now().year)) }, icon = "calendar") }
                        }
                }
                }
                HomeCard.QUICK_ADD -> androidx.compose.runtime.key("quickadd") { QuickAddBox(app, nav, Modifier.padding(top = 16.dp)) }
                HomeCard.PLAN -> {
                    androidx.compose.runtime.key("plan") {
                        com.hos.app.feature.plan.TodayPlanCard(app, s.settings, vm.today, { nav.navigate(Routes.plan(vm.today)) }, Modifier.padding(top = 16.dp))
                }
                }
                HomeCard.BALANCE -> {
                    androidx.compose.runtime.key("money") {
                        val sd = s.settings.monthStartDay
                        val month = if (sd > 1) "since " + Dates.shortDate(com.hos.app.core.money.MoneyPeriod.start(com.hos.app.core.money.MoneyPeriod.monthOf(vm.today, sd), sd))
                            else LocalDate.ofEpochDay(vm.today).month.getDisplayName(TextStyle.FULL, androidx.compose.ui.platform.LocalConfiguration.current.locales[0])
                        // One framed block: balance on top, the two action tiles nested inside with a smaller radius.
                        Column(Modifier.padding(top = 16.dp).fillMaxWidth().clip(CardShape).background(c.card).padding(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(start = 10.dp, top = 10.dp, bottom = 14.dp)) {
                                Box(Modifier.size(44.dp).clip(CircleShape).background(c.sageSoft), contentAlignment = Alignment.Center) {
                                    Icon(HosIcons.Wallet, null, tint = c.sage, modifier = Modifier.size(22.dp))
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("Available balance", fontSize = 13.sp, color = c.dim)
                                    Text(
                                        if (s.settings.hideBalance) Money.format(0, s.settings.currencySymbol, s.settings.symbolAfter, hide = true) else s.settings.money(s.totalMinor),
                                        style = DisplayNumberStyle.copy(fontSize = 30.sp), color = c.text, maxLines = 1,
                                    )
                                    if (s.savingsMinor != 0L) Text(
                                        "+ ${if (s.settings.hideBalance) Money.format(0, s.settings.currencySymbol, s.settings.symbolAfter, hide = true) else s.settings.money(s.savingsMinor)} in savings",
                                        fontSize = 13.sp, color = c.sage,
                                        modifier = Modifier.clickable { nav.navigate(Routes.WALLETS) }.padding(vertical = 4.dp),
                                    )
                                }
                                IconAction(
                                    if (s.settings.hideBalance) HosIcons.EyeOff else HosIcons.Eye,
                                    if (s.settings.hideBalance) "Show balance" else "Hide balance",
                                    tint = c.dim,
                                ) { vm.toggleHideBalance(!s.settings.hideBalance) }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                MoneyTile("Add", HosIcons.Plus, s.settings.money(s.monthIncome), if (sd > 1) "earned $month" else "earned in $month", c.sageSoft, c.sage, Modifier.weight(1f)) {
                                    nav.navigate(Routes.txn(type = TxnType.INCOME))
                                }
                                MoneyTile("Spend", HosIcons.Minus, s.settings.money(s.monthExpense), if (sd > 1) "spent $month" else "spent in $month", c.terraSoft, c.terra, Modifier.weight(1f)) {
                                    nav.navigate(Routes.txn(type = TxnType.EXPENSE))
                                }
                            }
                        }
                }
                }
                HomeCard.FORECAST -> {
                    androidx.compose.runtime.key("forecast") { ForecastCard(app, s.settings, s.totalMinor, vm.today, Modifier.padding(top = 16.dp)) }
                }
                HomeCard.FAVORITES -> {
                    androidx.compose.runtime.key("favorites") { com.hos.app.feature.money.FavoritesRow(app, s.settings, Modifier.padding(top = 16.dp)) }
                }
                HomeCard.RECENT -> {
                    if (s.recent.isNotEmpty()) {
                        androidx.compose.runtime.key("recentTitle") {
                            SectionTitle("Recent transactions", Modifier.padding(top = 6.dp), action = "See all", onAction = { nav.navigate(Routes.MONEY) { launchSingleTop = true } })
                        }
                        androidx.compose.runtime.key("recent") {
                            Group {
                                s.recent.forEach { row ->
                                    Box(Modifier.padding(horizontal = 12.dp, vertical = 2.dp)) { TxnLine(row, s.settings) { nav.navigate(Routes.txn(id = row.txn.id)) } }
                                }
                            }
                        }
                }
                }
                HomeCard.CHECKIN -> {
                    androidx.compose.runtime.key("checkin") { com.hos.app.feature.checkin.DailyCheckIn(app, vm.today, Modifier.padding(top = 16.dp), onHistory = { nav.navigate(Routes.MOODS) }) }
                }
                HomeCard.OVERDUE -> androidx.compose.runtime.key("overdue") { OverdueCard(app, vm.today, Modifier.padding(top = 16.dp)) { nav.navigate(Routes.TASKS) { launchSingleTop = true } } }
                HomeCard.TASKS -> {
                    androidx.compose.runtime.key("taskTitle") {
                        SectionTitle("Tasks", Modifier.padding(top = 6.dp), action = "New task", onAction = { nav.navigate(Routes.taskEdit()) })
                }
                androidx.compose.runtime.key("tasks") {
                    Group {
                        if (s.topTasks.isEmpty()) {
                            Text("Nothing due today.", color = c.dim, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp))
                        }
                        s.topTasks.forEachIndexed { i, row ->
                            if (i > 0) Divider()
                            HomeTaskRow(row, vm.today,
                                onCheck = { vm.complete(row) { undo -> snackbar?.show("Task completed", "Undo", undo) } },
                                onOpen = { nav.navigate(Routes.taskEdit(row.task.id)) })
                        }
                        if (s.tasksLeft > s.topTasks.size) {
                            Divider()
                            GroupLink("${s.tasksLeft - s.topTasks.size} more today") { nav.navigate(Routes.TASKS) { launchSingleTop = true } }
                        }
                    }
                }
                }
                HomeCard.HABITS -> {
                    androidx.compose.runtime.key("habitTitle") {
                        SectionTitle("Habits", Modifier.padding(top = 6.dp), action = "All habits", onAction = { nav.navigate(Routes.HABITS) { launchSingleTop = true } })
                }
                if (!s.hasHabits) {
                    androidx.compose.runtime.key("habitEmpty") {
                        EmptyState("growth", "No habits yet", "Habits live under a life goal. Start with what matters to you.", action = "Create a goal",
                            onAction = { nav.navigate(Routes.goalEdit(thenHabit = true)) })
                    }
                } else {
                    androidx.compose.runtime.key("habits") {
                        Group {
                            if (s.topHabits.isEmpty()) {
                                Text("No habits due today.", color = c.dim, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp))
                            }
                            s.topHabits.forEachIndexed { i, st ->
                                if (i > 0) Divider()
                                HomeHabitRow(st, vm.today, onOpen = { nav.navigate(Routes.habitDetail(st.habit.id)) },
                                    onToggle = { vm.toggleHabit(st.habit.id) }, onOpenEntry = { entryFor = st })
                            }
                        }
                        Text(
                            "Average strength ${(s.avgScore * 100).toInt()}%" + if (s.bestStreak > 1) ", best streak ${s.bestStreak} days" else "",
                            fontSize = 12.sp, color = c.faint, modifier = Modifier.padding(start = 18.dp, top = 8.dp),
                        )
                    }
                }
                }
            }
        }
    }

    entryFor?.let { st ->
        EntryDialog(st, vm.today, s.settings.skipEnabled, onSave = { v, n -> vm.setEntry(st.habit.id, v, n) }, onDismiss = { entryFor = null })
    }
}

@Composable
private fun DayHeader(today: Long, s: HomeUiState, onBackupFolder: (android.net.Uri) -> Unit, onBackupNow: () -> Unit) {
    val c = HosTheme.colors
    val pickFolder = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()) { uri -> uri?.let(onBackupFolder) }
    val date = LocalDate.ofEpochDay(today)
    val done = s.tasksDone + s.habitsDone
    val total = done + s.tasksLeft + (s.habitsDue - s.habitsDone)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 20.dp)) {
        Column(Modifier.weight(1f)) {
            Text(date.dayOfWeek.getDisplayName(TextStyle.FULL, androidx.compose.ui.platform.LocalConfiguration.current.locales[0]), fontSize = 15.sp, color = c.dim)
            Text(
                "${date.dayOfMonth} ${date.month.getDisplayName(TextStyle.FULL, androidx.compose.ui.platform.LocalConfiguration.current.locales[0])}",
                style = DisplayNumberStyle.copy(fontSize = 34.sp), color = c.text, modifier = Modifier.headingSemantics(),
            )
            if (s.settings.backupTreeUri.isEmpty()) {
                Text(
                    "Backup folder not set up · Set up",
                    fontSize = 13.sp, color = c.sage,
                    modifier = Modifier.padding(top = 4.dp).clickable(role = Role.Button, onClickLabel = "Choose backup folder") { pickFolder.launch(null) },
                )
            } else Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 4.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = "Back up now", onClick = onBackupNow),
            ) {
                Text(
                    if (s.settings.lastBackupAt > 0) "Last backup ${com.hos.app.core.time.Dates.relativeDay(com.hos.app.core.time.Dates.dayOf(s.settings.lastBackupAt))}" else "Never backed up",
                    fontSize = 13.sp, color = c.dim,
                )
                Icon(HosIcons.Upload, null, tint = c.dim, modifier = Modifier.padding(start = 6.dp).size(14.dp))
            }
        }
        if (total > 0) {
        Spacer(Modifier.width(12.dp))
        ProgressRing(done / total.toFloat(), size = 76.dp, stroke = 7.dp, label = "$done of $total done today") {
            Text("$done/$total", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = c.text)
        }
        }
    }
}

/** Tinted action tile: tap to record, shows this month's total for that side. */
@Composable
private fun MoneyTile(action: String, icon: ImageVector, amount: String, caption: String, bg: Color, accent: Color, modifier: Modifier, onClick: () -> Unit) {
    val c = HosTheme.colors
    Column(
        modifier.clip(ListRowShape).background(bg).clickable(role = Role.Button, onClickLabel = "$action money", onClick = onClick).padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(30.dp).clip(CircleShape).background(accent), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = c.bg, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(10.dp))
            Text(action, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.text)
        }
        Spacer(Modifier.height(18.dp))
        Text(amount, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(caption, fontSize = 12.sp, color = c.dim, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** One rounded container holding a list of rows separated by hairlines. */
@Composable
private fun Group(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(CardShape).background(HosTheme.colors.card), content = content)
}

@Composable
private fun Divider() {
    Box(Modifier.fillMaxWidth().padding(start = 60.dp).height(1.dp).background(HosTheme.colors.line))
}

@Composable
private fun GroupLink(text: String, onClick: () -> Unit) {
    Text(
        text, fontSize = 14.sp, color = HosTheme.colors.sage, fontWeight = FontWeight.Medium,
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 18.dp, vertical = 14.dp),
    )
}

@Composable
private fun HomeHabitRow(st: HabitStats, today: Long, onOpen: () -> Unit, onToggle: () -> Unit, onOpenEntry: () -> Unit) {
    val c = HosTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
    ) {
        ProgressRing(st.scoreToday.toFloat(), size = 34.dp, stroke = 4.dp, color = paletteColor(st.habit.color), label = "Strength ${(st.scoreToday * 100).toInt()}%")
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(st.habit.name, fontSize = 15.sp, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (st.currentStreak > 1) Text("${st.currentStreak} day streak", fontSize = 12.sp, color = c.faint)
        }
        CheckCell(st, today, onToggle = onToggle, onOpenEntry = onOpenEntry, size = 40.dp)
    }
}

@Composable
fun TxnLine(row: TxnRow, settings: AppSettings, showDay: Boolean = true, onClick: () -> Unit) {
    val c = HosTheme.colors
    val t = row.txn
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clip(ListRowShape).clickable(onClick = onClick).padding(vertical = 8.dp, horizontal = 2.dp),
    ) {
        IconBadge(if (t.type == TxnType.TRANSFER) "transfer" else row.catEmoji ?: "other", paletteColor(row.catColor ?: 10), size = 36.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(t.title.ifBlank { if (t.type == TxnType.TRANSFER) "Transfer" else row.catName ?: "Uncategorised" }, fontSize = 14.sp, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                (if (t.type == TxnType.TRANSFER) "${row.walletName} → ${row.toWalletName}" else row.walletName) + (if (showDay) " · " + Dates.relativeDay(Dates.dayOf(t.epochMillis)) else ""),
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
    val overdue = t.dueEpochDay != null && t.dueEpochDay < today
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 8.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
    ) {
        TaskCheckbox(t.priority, false, onCheck)
        Spacer(Modifier.width(4.dp))
        Column(Modifier.weight(1f)) {
            Text(t.title, fontSize = 15.sp, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val meta = listOfNotNull(if (overdue) "Overdue" else null, t.dueMinute?.let { Dates.time(it) }, row.habitName).joinToString(", ")
            if (meta.isNotEmpty()) Text(meta, fontSize = 12.sp, color = if (overdue) c.terra else c.faint, maxLines = 1)
        }
    }
}
