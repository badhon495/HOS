package com.hos.app.core.notifications

import com.hos.app.core.i18n.tr

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.hos.app.HosApplication
import com.hos.app.MainActivity
import com.hos.app.core.database.occurrenceAfter
import com.hos.app.core.money.Money
import com.hos.app.core.time.Dates
import kotlinx.coroutines.launch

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
                            Reminders.showSimple(context, Reminders.CH_BILLS, Reminders.billCode(id), tr("Due tomorrow: {0}", r.title.ifBlank { tr("recurring payment") }),
                                tr("{0} will be recorded tomorrow", amount), MainActivity.OPEN_BUDGET)
                        }
                        Reminders.scheduleBill(context, r, r.occurrenceAfter(r.nextMillis))
                    }
                    Reminders.ACTION_REVIEW -> {
                        Reminders.showSimple(context, Reminders.CH_REVIEW, Reminders.REVIEW_CODE, tr("Your week in review"),
                            tr("See your spending, habits and tasks for this week"), MainActivity.OPEN_REVIEW)
                        Reminders.scheduleReview(context, settings.firstDayOfWeek, settings.weeklyReview)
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
