package com.hos.app.core.widgets

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.Button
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
import androidx.glance.layout.Column
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.compose.runtime.collectAsState
import com.hos.app.HosApplication
import com.hos.app.MainActivity
import com.hos.app.core.database.HabitKind
import com.hos.app.core.database.WalletKind
import com.hos.app.core.database.totalOf
import com.hos.app.core.habits.observeStats
import com.hos.app.core.money.Money
import com.hos.app.core.time.Dates
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach

private val Context.app get() = applicationContext as HosApplication

private fun Context.open(target: String): Action =
    actionStartActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN, target))

private val IdKey = ActionParameters.Key<Long>("id")

/** Live while a widget session runs; [refreshWidgets] restarts the session for changes made later. */
private suspend fun <T> GlanceAppWidget.show(flow: Flow<T>, content: @Composable (T) -> Unit) {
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

@Composable
private fun Title(text: String, onClick: Action) =
    Text(text, GlanceModifier.fillMaxWidth().clickable(onClick), TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 13.sp))

@Composable
private fun Empty(text: String) = Text(text, style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 14.sp))

// ---------- Balance ----------

class BalanceWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.app
        val balance = combine(app.database.moneyDao().observeWalletBalances(), app.prefs.settings) { wallets, s ->
            val total = wallets.totalOf(WalletKind.LIQUID)
            // The home screen has no lock: hide the amount whenever the app itself would.
            Money.format(total, s.currencySymbol, s.symbolAfter, hide = s.privacyMode || s.hideBalance || s.appLock)
        }
        show(balance) { text ->
            Title("Available balance", context.open(MainActivity.OPEN_BUDGET))
            Text(text, GlanceModifier.clickable(context.open(MainActivity.OPEN_BUDGET)), TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 24.sp, fontWeight = FontWeight.Bold))
            Spacer(GlanceModifier.height(8.dp))
            Button("Spend", context.open(MainActivity.OPEN_SPEND))
        }
    }
}

// ---------- Today's tasks ----------

class TasksWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val today = Dates.today()
        val dao = context.app.database.taskDao()
        val data = combine(dao.observeLeftToday(today), dao.observeTopToday(today, 20)) { left, rows -> left to rows }
        show(data) { (left, rows) ->
            Title("Tasks today · $left left", context.open(MainActivity.OPEN_TASKS))
            if (rows.isEmpty()) Empty("All done for today")
            LazyColumn {
                items(rows, itemId = { it.task.id }) { row ->
                    CheckBox(
                        checked = false,
                        onCheckedChange = actionRunCallback<CompleteTask>(actionParametersOf(IdKey to row.task.id)),
                        text = row.task.title,
                        modifier = GlanceModifier.fillMaxWidth(),
                    )
                }
            }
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
            Title("Habits today · ${due.count { it.doneToday }}/${due.size}", context.open(MainActivity.OPEN_HABITS))
            if (due.isEmpty()) Empty("Nothing due today")
            LazyColumn {
                items(due, itemId = { it.habit.id }) { h ->
                    // Measurable habits need a number: open the app instead of toggling.
                    val action = if (h.habit.kind == HabitKind.YES_NO) actionRunCallback<ToggleHabit>(actionParametersOf(IdKey to h.habit.id))
                    else context.open(MainActivity.OPEN_HABITS)
                    CheckBox(checked = h.doneToday, onCheckedChange = action, text = h.habit.name, modifier = GlanceModifier.fillMaxWidth())
                }
            }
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
            Title("Favourites · tap to add", context.open(MainActivity.OPEN_BUDGET))
            if (favs.isEmpty()) Empty("Star a record in HOS to see it here")
            LazyColumn {
                items(favs, itemId = { it.id }) { f ->
                    val amount = Money.format(f.amountMinor, s.currencySymbol, s.symbolAfter, hide = s.privacyMode || s.appLock)
                    Text(
                        "＋ ${f.title} · $amount",
                        GlanceModifier.fillMaxWidth().padding(vertical = 6.dp).clickable(actionRunCallback<AddFavorite>(actionParametersOf(FavKey to f.id))),
                        TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 15.sp),
                    )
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
                val taskIds = com.hos.app.core.money.BudgetMath.ids(s.planTasks)
                val habitIds = com.hos.app.core.money.BudgetMath.ids(s.planHabits)
                (open + done).filter { it.task.id in taskIds }.distinctBy { it.task.id } to habits.filter { it.habit.id in habitIds }
            }
        }
        show(data) { plan ->
            Title("Today's plan", context.open(com.hos.app.Routes.plan(today)))
            if (plan == null || (plan.first.isEmpty() && plan.second.isEmpty())) Empty("No plan yet — tap to plan today")
            else LazyColumn {
                items(plan.first, itemId = { it.task.id }) { row ->
                    CheckBox(
                        checked = row.task.completedAt != null,
                        onCheckedChange = actionRunCallback<CompleteTask>(actionParametersOf(IdKey to row.task.id)),
                        text = row.task.title, modifier = GlanceModifier.fillMaxWidth(),
                    )
                }
                items(plan.second, itemId = { -it.habit.id }) { h ->
                    val action = if (h.habit.kind == HabitKind.YES_NO) actionRunCallback<ToggleHabit>(actionParametersOf(IdKey to h.habit.id))
                    else context.open(MainActivity.OPEN_HABITS)
                    CheckBox(checked = h.doneToday, onCheckedChange = action, text = h.habit.name, modifier = GlanceModifier.fillMaxWidth())
                }
            }
        }
    }
}

// ---------- Mood ----------

class MoodWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val today = Dates.today()
        val mood = context.app.database.habitDao().observeDayNote(today).map { it?.mood ?: 0 }
        show(mood) { m ->
            Title(if (m == 0) "How was today?" else "Today: ${com.hos.app.feature.checkin.MOOD_NAMES[m - 1]}", context.open(MainActivity.OPEN_HOME))
            Spacer(GlanceModifier.height(6.dp))
            androidx.glance.layout.Row(GlanceModifier.fillMaxWidth()) {
                com.hos.app.feature.checkin.MOOD_FACES.forEachIndexed { i, face ->
                    Text(
                        face,
                        GlanceModifier.defaultWeight().padding(vertical = 6.dp)
                            .then(if (m == i + 1) GlanceModifier.background(GlanceTheme.colors.secondaryContainer).cornerRadius(12.dp) else GlanceModifier)
                            .clickable(actionRunCallback<SetMood>(actionParametersOf(MoodKey to i + 1))),
                        TextStyle(fontSize = 26.sp, textAlign = androidx.glance.text.TextAlign.Center),
                    )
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
        dao.upsertDayNote((dao.dayNote(today) ?: com.hos.app.core.database.DayNote(today)).copy(mood = mood))
    }
}

class FavoritesWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = FavoritesWidget() }
class PlanWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = PlanWidget() }
class MoodWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget = MoodWidget() }
