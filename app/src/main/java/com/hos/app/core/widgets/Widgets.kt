package com.hos.app.core.widgets

import com.hos.app.core.i18n.tr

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
            Title(tr("Available balance"), context.open(MainActivity.OPEN_BUDGET))
            Text(text, GlanceModifier.clickable(context.open(MainActivity.OPEN_BUDGET)), TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 24.sp, fontWeight = FontWeight.Bold))
            Spacer(GlanceModifier.height(8.dp))
            Button(tr("Spend"), context.open(MainActivity.OPEN_SPEND))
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
            Title(tr("Tasks today · {0} left", left), context.open(MainActivity.OPEN_TASKS))
            if (rows.isEmpty()) Empty(tr("All done for today"))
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
            Title(tr("Habits today · {0}/{1}", due.count { it.doneToday }, due.size), context.open(MainActivity.OPEN_HABITS))
            if (due.isEmpty()) Empty(tr("Nothing due today"))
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

/** Redraws every placed widget after any write the widgets show, from anywhere in the app. Runs for the process lifetime. */
@OptIn(FlowPreview::class)
suspend fun refreshWidgets(app: HosApplication) {
    combine(
        app.database.invalidationTracker.createFlow("wallet", "txn", "task", "habit", "habit_entry"),
        app.prefs.settings,
    ) { _, _ -> }.debounce(1_000).collect {
        BalanceWidget().updateAll(app)
        TasksWidget().updateAll(app)
        HabitsWidget().updateAll(app)
    }
}
