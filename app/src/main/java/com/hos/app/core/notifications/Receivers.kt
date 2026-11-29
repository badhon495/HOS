package com.hos.app.core.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.hos.app.HosApplication
import com.hos.app.MainActivity
import com.hos.app.core.database.occurrenceAfter
import com.hos.app.core.money.Money
import com.hos.app.core.time.Dates
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import com.hos.app.core.habits.observeStats

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as HosApplication
        val id = intent.getLongExtra(Reminders.EXTRA_ID, -1) // weekly review uses 0
        if (id < 0) return
        val pending = goAsync()
        app.applicationScope.launch {
            try {
                val settings = app.prefs.current()
                when (intent.action) {
                    Reminders.ACTION_HABIT -> {
                        val h = app.database.habitDao().habit(id) ?: return@launch
                        val done = app.habits.isDoneToday(h, Dates.today())
                        if (settings.habitReminders && !done) Reminders.showHabit(context, h)
                        Reminders.scheduleHabit(context, h)
                    }
                    Reminders.ACTION_HABIT_SNOOZE -> Reminders.snoozeHabit(context, id)
                    Reminders.ACTION_HABIT_SNOOZED -> {
                        val h = app.database.habitDao().habit(id) ?: return@launch
                        if (settings.habitReminders && !app.habits.isDoneToday(h, Dates.today())) Reminders.showHabit(context, h, "Snoozed reminder")
                    }
                    Reminders.ACTION_HABIT_NUDGE -> {
                        if (settings.habitNudge && settings.habitReminders) {
                            val left = app.database.habitDao().observeStats(Dates.today()).first()
                                .filter { it.dueToday && !it.doneToday && (it.habit.reminderMinute != null || it.habit.prayer != null) }
                            if (left.isNotEmpty()) Reminders.showSimple(context, Reminders.CH_HABITS, Reminders.HABIT_NUDGE_CODE,
                                "${left.size} habit${if (left.size == 1) "" else "s"} still to do today",
                                left.joinToString(", ") { it.habit.name }, MainActivity.OPEN_HABITS)
                        }
                        Reminders.scheduleDaily(context, Reminders.ACTION_HABIT_NUDGE, Reminders.HABIT_NUDGE_CODE, settings.habitNudgeMinute, settings.habitNudge)
                    }
                    Reminders.ACTION_HABIT_DONE -> {
                        app.habits.markDone(id, Dates.today())
                        Reminders.cancelNotification(context, Reminders.habitCode(id))
                    }
                    Reminders.ACTION_TASK -> {
                        val t = app.database.taskDao().task(id) ?: return@launch
                        if (settings.taskReminders && t.completedAt == null) Reminders.showTask(context, t)
                    }
                    Reminders.ACTION_BILL -> {
                        val r = app.database.moneyDao().recurring(id) ?: return@launch
                        if (settings.billReminders) {
                            val amount = Money.format(r.amountMinor, settings.currencySymbol, settings.symbolAfter, settings.privacyMode)
                            Reminders.showSimple(context, Reminders.CH_BILLS, Reminders.billCode(id), "Due tomorrow: ${r.title.ifBlank { "recurring payment" }}",
                                "$amount will be recorded tomorrow", MainActivity.OPEN_BUDGET)
                        }
                        Reminders.scheduleBill(context, r, r.occurrenceAfter(r.nextMillis))
                    }
                    Reminders.ACTION_REVIEW -> {
                        Reminders.showSimple(context, Reminders.CH_REVIEW, Reminders.REVIEW_CODE, "Your week in review",
                            "See your spending, habits and tasks for this week", MainActivity.OPEN_REVIEW)
                        Reminders.scheduleReview(context, settings.firstDayOfWeek, settings.weeklyReview)
                    }
                    Reminders.ACTION_DEBT -> {
                        val d = app.database.moneyDao().debt(id) ?: return@launch
                        if (d.settledAt == null) {
                            val amount = Money.format(d.remainingMinor, settings.currencySymbol, settings.symbolAfter, settings.privacyMode)
                            Reminders.showSimple(context, Reminders.CH_BILLS, Reminders.debtCode(id),
                                if (d.iOwe) "Pay back ${d.person} today" else "${d.person} owes you today",
                                "$amount due" + if (d.note.isNotBlank()) " · ${d.note}" else "", MainActivity.OPEN_BUDGET)
                        }
                    }
                    Reminders.ACTION_PLAN -> {
                        if (settings.planReminder && settings.on(com.hos.app.core.datastore.Feature.PLAN) && settings.planDay != Dates.today() + 1) {
                            Reminders.showSimple(context, Reminders.CH_DAILY, Reminders.PLAN_CODE, "Plan tomorrow?",
                                "Pick your top tasks and habits for tomorrow", com.hos.app.Routes.plan(Dates.today() + 1))
                        }
                        Reminders.scheduleDaily(context, Reminders.ACTION_PLAN, Reminders.PLAN_CODE, settings.planReminderMinute, settings.planReminder)
                    }
                    Reminders.ACTION_MORNING -> {
                        if (settings.morningSummary) DailySummary.text(app)?.let { (title, text) ->
                            val buttons = buildList {
                                if (settings.on(com.hos.app.core.datastore.Feature.PLAN) && settings.planDay != Dates.today()) add("Plan today" to com.hos.app.Routes.plan(Dates.today()))
                                add("Open Home" to MainActivity.OPEN_HOME)
                            }
                            Reminders.showWithOpens(context, Reminders.CH_DAILY, Reminders.MORNING_CODE, title, text, MainActivity.OPEN_HOME, buttons)
                        }
                        Reminders.scheduleDaily(context, Reminders.ACTION_MORNING, Reminders.MORNING_CODE, settings.morningSummaryMinute, settings.morningSummary)
                    }
                    Reminders.ACTION_CHECKIN -> {
                        val today = Dates.today()
                        val mood = app.database.habitDao().dayNote(today)?.mood ?: 0
                        if (settings.checkinReminder && settings.on(com.hos.app.core.datastore.Feature.CHECKIN) && mood == 0) Reminders.showCheckIn(context)
                        Reminders.scheduleDaily(context, Reminders.ACTION_CHECKIN, Reminders.CHECKIN_CODE, settings.checkinMinute, settings.checkinReminder)
                    }
                    Reminders.ACTION_MOOD -> {
                        val today = Dates.today()
                        val dao = app.database.habitDao()
                        dao.upsertDayNote((dao.dayNote(today) ?: com.hos.app.core.database.DayNote(today)).copy(mood = id.toInt().coerceIn(1, 5)))
                        Reminders.cancelNotification(context, Reminders.CHECKIN_CODE)
                    }
                    Reminders.ACTION_QUIT_MILESTONE -> {
                        val q = app.database.habitDao().quit(id) ?: return@launch
                        com.hos.app.core.habits.QuitMath.reachedMilestone(q, System.currentTimeMillis())?.let { days ->
                            Reminders.showSimple(context, Reminders.CH_QUIT, Reminders.quitCode(id), "${com.hos.app.core.habits.QuitMath.milestoneLabel(days)} free of ${q.name}",
                                q.reason.ifBlank { "Keep going. Every day counts." }, com.hos.app.Routes.GROWTH)
                        }
                        Reminders.scheduleQuit(context, q)
                    }
                    Reminders.ACTION_TASK_DONE -> {
                        app.database.taskDao().task(id)?.let { app.tasks.complete(it) }
                        Reminders.cancelNotification(context, Reminders.taskCode(id))
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}

/** Alarms don't survive reboot, app update or clock/zone changes: re-arm all. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as HosApplication
        val pending = goAsync()
        app.applicationScope.launch {
            try { app.rescheduleAll() } finally { pending.finish() }
        }
    }
}
