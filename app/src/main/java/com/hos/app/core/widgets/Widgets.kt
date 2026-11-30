package com.hos.app.core.widgets

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.Button
import androidx.glance.ButtonDefaults
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.CheckBox
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.hos.app.HosApplication
import com.hos.app.MainActivity
import com.hos.app.Routes
import com.hos.app.core.database.DayNote
import com.hos.app.core.database.HabitKind
import com.hos.app.core.database.TaskRow
import com.hos.app.core.database.TxnType
import com.hos.app.core.database.WalletKind
import com.hos.app.core.database.totalOf
import com.hos.app.core.habits.HabitStats
import com.hos.app.core.habits.observeStats
import com.hos.app.core.money.BudgetMath
import com.hos.app.core.money.Money
import com.hos.app.core.money.MoneyPeriod
import com.hos.app.core.time.Dates
import com.hos.app.feature.checkin.MOOD_FACES
import com.hos.app.feature.checkin.MOOD_NAMES
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach

private val Context.app get() = applicationContext as HosApplication

private fun Context.open(target: String): Action =
    actionStartActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN, target))

private val IdKey = ActionParameters.Key<Long>("id")

/** Live while a widget session runs; [refreshWidgets] restarts the session for changes made later. */
private suspend fun <T> GlanceAppWidget.show(flow: Flow<T>, content: @Composable androidx.glance.layout.ColumnScope.(T) -> Unit) {
    val initial = flow.first()
    provideContent {
        val value by flow.collectAsState(initial)
        GlanceTheme {
            Column(GlanceModifier.fillMaxSize().appWidgetBackground().background(GlanceTheme.colors.widgetBackground).cornerRadius(20.dp).padding(14.dp)) {
                content(value)
            }
        }
    }
}

// ---------- Shared pieces ----------

/** Accent title on the left, a small count or hint on the right; the whole row opens the app. */
@Composable
private fun Header(title: String, trailing: String, onClick: Action) =
    Row(GlanceModifier.fillMaxWidth().clickable(onClick), verticalAlignment = Alignment.CenterVertically) {
        Text(title, GlanceModifier.defaultWeight(), TextStyle(color = GlanceTheme.colors.primary, fontSize = 15.sp, fontWeight = FontWeight.Bold), maxLines = 1)
        Text(trailing, style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.Medium), maxLines = 1)
    }

@Composable
private fun Progress(done: Int, total: Int) {
    Spacer(GlanceModifier.height(8.dp))
    if (total == 0) return
    LinearProgressIndicator(
        progress = done.toFloat() / total,
        modifier = GlanceModifier.fillMaxWidth().height(6.dp).cornerRadius(3.dp),
        color = GlanceTheme.colors.primary,
        backgroundColor = GlanceTheme.colors.surfaceVariant,
    )
    Spacer(GlanceModifier.height(6.dp))
}

@Composable
private fun Empty(emoji: String, text: String) =
    Column(GlanceModifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
        Text(emoji, style = TextStyle(fontSize = 28.sp))
        Text(text, style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 13.sp, textAlign = TextAlign.Center))
    }

/** Checkbox row with a title, an optional grey line under it, and an optional trailing badge. */
@Composable
private fun CheckRow(checked: Boolean, onCheck: Action, title: String, meta: String?, metaColor: ColorProvider?, dot: ColorProvider?, badge: String?) =
    Row(GlanceModifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        CheckBox(checked = checked, onCheckedChange = onCheck, text = "")
        Column(GlanceModifier.defaultWeight()) {
            Text(
                title,
                style = TextStyle(color = if (checked) GlanceTheme.colors.onSurfaceVariant else GlanceTheme.colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium),
                maxLines = 1,
            )
            if (meta != null) Text(meta, style = TextStyle(color = metaColor ?: GlanceTheme.colors.onSurfaceVariant, fontSize = 11.sp), maxLines = 1)
        }
        if (badge != null) Text(badge, GlanceModifier.padding(start = 6.dp), TextStyle(color = GlanceTheme.colors.tertiary, fontSize = 12.sp, fontWeight = FontWeight.Bold))
        if (dot != null) {
            Spacer(GlanceModifier.width(6.dp))
            Box(GlanceModifier.size(8.dp).cornerRadius(4.dp).background(dot)) {}
        }
    }

@Composable
private fun priorityColor(p: Int): ColorProvider? = when (p) {
    1 -> GlanceTheme.colors.error
    2 -> GlanceTheme.colors.tertiary
    3 -> GlanceTheme.colors.primary
    else -> null
}

@Composable
private fun TaskItem(row: TaskRow, today: Long) {
    val t = row.task
    val overdue = t.completedAt == null && t.dueEpochDay != null && t.dueEpochDay < today
    val meta = listOfNotNull(
        if (overdue) "Overdue · ${Dates.relativeDay(t.dueEpochDay!!)}" else t.dueMinute?.let { Dates.time(it) },
        row.listName,
        if (row.subtaskCount > 0) "${row.subtaskDone}/${row.subtaskCount}" else null,
    ).joinToString(" · ").ifEmpty { null }
    CheckRow(
        checked = t.completedAt != null,
        onCheck = actionRunCallback<CompleteTask>(actionParametersOf(IdKey to t.id)),
        title = t.title,
        meta = meta,
        metaColor = if (overdue) GlanceTheme.colors.error else null,
        dot = priorityColor(t.priority),
        badge = null,
    )
}

@Composable
private fun HabitItem(context: Context, h: HabitStats) {
    // Measurable habits need a number: open the app instead of toggling.
    val action = if (h.habit.kind == HabitKind.YES_NO) actionRunCallback<ToggleHabit>(actionParametersOf(IdKey to h.habit.id))
    else context.open(MainActivity.OPEN_HABITS)
    CheckRow(
        checked = h.doneToday,
        onCheck = action,
        title = h.habit.name,
        meta = h.bestStreak.takeIf { it > 1 }?.let { "Best $it days" },
        metaColor = null,
        dot = null,
        badge = h.currentStreak.takeIf { it > 0 }?.let { "🔥 $it" },
    )
}

// ---------- Balance ----------

class BalanceWidget : GlanceAppWidget() {
    private class Data(val total: String, val spent: String, val income: String, val period: String, val hidden: Boolean)

    @OptIn(ExperimentalCoroutinesApi::class)
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.app
        val dao = app.database.moneyDao()
        val data = app.prefs.settings.flatMapLatest { s ->
            val month = MoneyPeriod.monthOf(Dates.today(), s.monthStartDay)
            val from = Dates.startOfDay(MoneyPeriod.start(month, s.monthStartDay))
            combine(dao.observeWalletBalances(), dao.observeTotals(from, Long.MAX_VALUE)) { wallets, totals ->
                // The home screen has no lock: hide amounts whenever the app itself would.
                val hide = s.privacyMode || s.hideBalance || s.appLock
                fun fmt(v: Long) = Money.format(v, s.currencySymbol, s.symbolAfter, hide = hide)
                Data(fmt(wallets.totalOf(WalletKind.LIQUID)), fmt(totals.expense), fmt(totals.income), Dates.month(month.toEpochDay()), hide)
            }
        }
        show(data) { d ->
            val openMoney = context.open(MainActivity.OPEN_MONEY)
            Header("Balance", d.period, openMoney)
            Spacer(GlanceModifier.height(4.dp))
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(GlanceModifier.defaultWeight().clickable(openMoney)) {
                    Text(d.total, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 28.sp, fontWeight = FontWeight.Bold), maxLines = 1)
                    if (!d.hidden) Row(GlanceModifier.padding(top = 2.dp)) {
                        Text("↓ ${d.spent}", GlanceModifier.padding(end = 12.dp), TextStyle(color = GlanceTheme.colors.error, fontSize = 12.sp, fontWeight = FontWeight.Medium), maxLines = 1)
                        Text("↑ ${d.income}", style = TextStyle(color = GlanceTheme.colors.primary, fontSize = 12.sp, fontWeight = FontWeight.Medium), maxLines = 1)
                    }
                }
                Button("＋ Spend", context.open(MainActivity.OPEN_SPEND), colors = ButtonDefaults.buttonColors(GlanceTheme.colors.primaryContainer, GlanceTheme.colors.onPrimaryContainer))
            }
        }
    }
}

// ---------- Today's tasks ----------

class TasksWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val today = Dates.today()
        val dao = context.app.database.taskDao()
        val data = combine(
            dao.observeLeftToday(today), dao.observeDoneToday(Dates.startOfDay(today), Dates.startOfDay(today + 1)), dao.observeTopToday(today, 20),
        ) { left, done, rows -> Triple(left, done, rows) }
        show(data) { (left, done, rows) ->
            Header("Tasks today", "$done/${left + done} done", context.open(MainActivity.OPEN_TASKS))
            Progress(done, left + done)
            if (rows.isEmpty()) Empty("🎉", "All done for today")
            else LazyColumn { items(rows, itemId = { it.task.id }) { TaskItem(it, today) } }
        }
    }
}

class CompleteTask : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val app = context.app
        app.database.taskDao().task(parameters[IdKey] ?: return)?.let { app.tasks.complete(it) }
    }
}

// ---------- Today's habits ----------

class HabitsWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val today = Dates.today()
        val habits = context.app.database.habitDao().observeStats(today).map { all ->
            all.filter { it.dueToday }.sortedWith(compareBy({ it.habit.priority }, { it.habit.position }))
        }
        show(habits) { due ->
            val done = due.count { it.doneToday }
            Header("Habits today", "$done/${due.size}", context.open(MainActivity.OPEN_HABITS))
            Progress(done, due.size)
            if (due.isEmpty()) Empty("🌿", "Nothing due today")
            else LazyColumn { items(due, itemId = { it.habit.id }) { HabitItem(context, it) } }
        }
    }
}

class ToggleHabit : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        context.app.habits.toggle(parameters[IdKey] ?: return, Dates.today())
    }
}

class BalanceWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = BalanceWidget() }
class TasksWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = TasksWidget() }
class HabitsWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = HabitsWidget() }

/** Tables each widget reads; a write redraws only the widgets that show it. */
private val widgetTables: List<Pair<GlanceAppWidget, Set<String>>> = listOf(
    BalanceWidget() to setOf("wallet", "txn"),
    TasksWidget() to setOf("task", "task_list", "habit"),
    HabitsWidget() to setOf("habit", "habit_entry"),
    FavoritesWidget() to setOf("favorite"),
    PlanWidget() to setOf("task", "task_list", "habit", "habit_entry"),
    MoodWidget() to setOf("day_note"),
)

/**
 * Redraws placed widgets after writes they show, from anywhere in the app. Runs for the process lifetime.
 * Changed tables are collected through the debounce, so a burst of writes still redraws every affected widget once.
 */
@OptIn(FlowPreview::class)
suspend fun refreshWidgets(app: HosApplication) {
    val all = widgetTables.flatMap { it.second }.toSet()
    val pending = HashSet<String>()
    merge(
        app.database.invalidationTracker.createFlow(*all.toTypedArray()).map { tables -> tables.map { it.lowercase() }.toSet() },
        app.prefs.settings.map { all }, // display settings (currency, privacy) touch every widget
    ).onEach { synchronized(pending) { pending += it } }.debounce(1_000).collect {
        val changed = synchronized(pending) { pending.toSet().also { pending.clear() } }
        widgetTables.forEach { (widget, tables) -> if (tables.any { it in changed }) widget.updateAll(app) }
    }
}

// ---------- Favourites ----------

private val FavKey = ActionParameters.Key<Long>("fav")
private val MoodKey = ActionParameters.Key<Int>("mood")

class FavoritesWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.app
        val data = combine(app.database.moneyDao().observeFavorites(), app.prefs.settings) { favs, s -> favs to s }
        show(data) { (favs, s) ->
            Header("Favourites", "Tap to add", context.open(MainActivity.OPEN_MONEY))
            Spacer(GlanceModifier.height(8.dp))
            if (favs.isEmpty()) Empty("⭐", "Star a record in HOS to see it here")
            else LazyColumn {
                items(favs, itemId = { it.id }) { f ->
                    val amount = Money.format(f.amountMinor, s.currencySymbol, s.symbolAfter, hide = s.privacyMode || s.appLock)
                    val income = f.type == TxnType.INCOME
                    Column(GlanceModifier.fillMaxWidth().padding(bottom = 6.dp)) {
                        Row(
                            GlanceModifier.fillMaxWidth().cornerRadius(14.dp).background(GlanceTheme.colors.secondaryContainer).padding(horizontal = 12.dp, vertical = 10.dp)
                                .clickable(actionRunCallback<AddFavorite>(actionParametersOf(FavKey to f.id))),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("＋", GlanceModifier.padding(end = 8.dp), TextStyle(color = GlanceTheme.colors.primary, fontSize = 16.sp, fontWeight = FontWeight.Bold))
                            Text(f.title, GlanceModifier.defaultWeight(), TextStyle(color = GlanceTheme.colors.onSecondaryContainer, fontSize = 14.sp, fontWeight = FontWeight.Medium), maxLines = 1)
                            Text(
                                (if (income) "+" else "−") + amount,
                                style = TextStyle(color = if (income) GlanceTheme.colors.primary else GlanceTheme.colors.onSecondaryContainer, fontSize = 13.sp, fontWeight = FontWeight.Bold),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

class AddFavorite : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val app = context.app
        val fav = app.database.backupDao().favorites().firstOrNull { it.id == parameters[FavKey] } ?: return
        app.money.addFavorite(fav)
        android.widget.Toast.makeText(context, "Added ${fav.title}", android.widget.Toast.LENGTH_SHORT).show()
    }
}

// ---------- Today's plan ----------

class PlanWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.app
        val today = Dates.today()
        val data = combine(
            app.prefs.settings, app.database.taskDao().observeOpen(), app.database.taskDao().observeCompleted(), app.database.habitDao().observeStats(today),
        ) { s, open, done, habits ->
            if (s.planDay != today) null else {
                val taskIds = BudgetMath.ids(s.planTasks)
                val habitIds = BudgetMath.ids(s.planHabits)
                (open + done).filter { it.task.id in taskIds }.distinctBy { it.task.id } to habits.filter { it.habit.id in habitIds }
            }
        }
        show(data) { plan ->
            val openPlan = context.open(Routes.plan(today))
            if (plan == null || (plan.first.isEmpty() && plan.second.isEmpty())) {
                Header("Today's plan", Dates.weekdayLetter(today), openPlan)
                Column(GlanceModifier.fillMaxSize().clickable(openPlan), horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
                    Text("🗓️", style = TextStyle(fontSize = 28.sp))
                    Text("No plan yet — tap to plan today", style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 13.sp, textAlign = TextAlign.Center))
                }
            } else {
                val total = plan.first.size + plan.second.size
                val done = plan.first.count { it.task.completedAt != null } + plan.second.count { it.doneToday }
                Header("Today's plan", "$done/$total", openPlan)
                Progress(done, total)
                LazyColumn {
                    items(plan.first, itemId = { it.task.id }) { TaskItem(it, today) }
                    items(plan.second, itemId = { -it.habit.id }) { HabitItem(context, it) }
                }
            }
        }
    }
}

// ---------- Mood ----------

class MoodWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val today = Dates.today()
        // Last 7 days, today included, as a strip under the picker.
        val week = context.app.database.habitDao().observeDayNotes(today - 6, today + 1).map { notes ->
            val byDay = notes.associateBy(DayNote::epochDay)
            (today - 6..today).map { it to (byDay[it]?.mood ?: 0) }
        }
        show(week) { days ->
            val m = days.last().second
            Header(if (m == 0) "How was today?" else "Today felt ${MOOD_NAMES[m - 1].lowercase()}", "This week", context.open(MainActivity.OPEN_HOME))
            Spacer(GlanceModifier.height(6.dp))
            Row(GlanceModifier.fillMaxWidth()) {
                MOOD_FACES.forEachIndexed { i, face ->
                    Text(
                        face,
                        GlanceModifier.defaultWeight().padding(vertical = 6.dp)
                            .then(if (m == i + 1) GlanceModifier.background(GlanceTheme.colors.primaryContainer).cornerRadius(12.dp) else GlanceModifier)
                            .clickable(actionRunCallback<SetMood>(actionParametersOf(MoodKey to i + 1))),
                        TextStyle(fontSize = 26.sp, textAlign = TextAlign.Center),
                    )
                }
            }
            Spacer(GlanceModifier.height(6.dp))
            Row(GlanceModifier.fillMaxWidth().cornerRadius(12.dp).background(GlanceTheme.colors.secondaryContainer).padding(vertical = 6.dp)) {
                days.forEach { (day, mood) ->
                    Column(GlanceModifier.defaultWeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            Dates.weekdayLetter(day),
                            style = TextStyle(
                                color = if (day == today) GlanceTheme.colors.primary else GlanceTheme.colors.onSurfaceVariant,
                                fontSize = 10.sp, fontWeight = if (day == today) FontWeight.Bold else FontWeight.Normal,
                            ),
                        )
                        Text(if (mood == 0) "·" else MOOD_FACES[mood - 1], style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 15.sp))
                    }
                }
            }
        }
    }
}

class SetMood : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val dao = context.app.database.habitDao()
        val today = Dates.today()
        val mood = parameters[MoodKey] ?: return
        dao.upsertDayNote((dao.dayNote(today) ?: DayNote(today)).copy(mood = mood))
    }
}

class FavoritesWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = FavoritesWidget() }
class PlanWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = PlanWidget() }
class MoodWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = MoodWidget() }
