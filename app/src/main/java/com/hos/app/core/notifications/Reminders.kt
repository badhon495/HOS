package com.hos.app.core.notifications

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.hos.app.MainActivity
import com.hos.app.R
import com.hos.app.core.database.Habit
import com.hos.app.core.database.HabitKind
import com.hos.app.core.database.RecurringTxn
import com.hos.app.core.database.TxnType
import com.hos.app.core.time.Dates
import com.hos.app.core.database.Task
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

object Reminders {
    const val CH_HABITS = "habits"
    const val CH_TASKS = "tasks"
    const val CH_BUDGET = "budget"
    const val CH_BILLS = "bills"
    const val CH_REVIEW = "review"

    const val ACTION_HABIT = "com.hos.app.HABIT_REMINDER"
    const val ACTION_HABIT_DONE = "com.hos.app.HABIT_DONE"
    const val ACTION_TASK = "com.hos.app.TASK_REMINDER"
    const val ACTION_TASK_DONE = "com.hos.app.TASK_DONE"
    const val ACTION_BILL = "com.hos.app.BILL_REMINDER"
    const val ACTION_REVIEW = "com.hos.app.WEEKLY_REVIEW"
    const val ACTION_DEBT = "com.hos.app.DEBT_DUE"
    const val ACTION_PLAN = "com.hos.app.PLAN_NUDGE"
    const val ACTION_MORNING = "com.hos.app.MORNING_SUMMARY"
    const val ACTION_CHECKIN = "com.hos.app.CHECKIN_REMINDER"
    const val ACTION_HABIT_SNOOZE = "com.hos.app.HABIT_SNOOZE"
    const val ACTION_HABIT_SNOOZED = "com.hos.app.HABIT_SNOOZED"
    const val ACTION_HABIT_NUDGE = "com.hos.app.HABIT_NUDGE"
    const val ACTION_MOOD = "com.hos.app.SET_MOOD"
    const val CH_DAILY = "daily"
    const val CH_QUIT = "quit"
    const val ACTION_QUIT_MILESTONE = "com.hos.app.QUIT_MILESTONE"
    const val EXTRA_ID = "id"

    private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    fun habitCode(id: Long) = (id * 10 + 1).toInt()
    fun taskCode(id: Long) = (id * 10 + 2).toInt()
    fun budgetCode(id: Long) = (id * 10 + 3).toInt()
    fun billCode(id: Long) = (id * 10 + 4).toInt()
    const val REVIEW_CODE = 9
    const val PLAN_CODE = 19
    const val MORNING_CODE = 29
    const val CHECKIN_CODE = 39
    const val HABIT_NUDGE_CODE = 49
    private const val SNOOZE_MS = 60 * 60_000L
    fun debtCode(id: Long) = (id * 10 + 8).toInt()
    /** Negative so it can't meet the positive id*10+n codes or the fixed ones above. */
    fun quitCode(id: Long) = -(id * 10 + 1).toInt()

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.deleteNotificationChannel("sms") // removed SMS suggestions feature
        nm.createNotificationChannels(
            listOf(
                NotificationChannel(CH_HABITS, "Habit reminders", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(CH_TASKS, "Task reminders", NotificationManager.IMPORTANCE_HIGH),
                NotificationChannel(CH_BUDGET, "Budget alerts", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(CH_BILLS, "Bill reminders", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(CH_REVIEW, "Weekly review", NotificationManager.IMPORTANCE_LOW),
                NotificationChannel(CH_DAILY, "Daily plan & summary", NotificationManager.IMPORTANCE_LOW),
                NotificationChannel(CH_QUIT, "Quit milestones", NotificationManager.IMPORTANCE_DEFAULT),
            ),
        )
    }

    private fun receiverIntent(context: Context, action: String, id: Long, code: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context, code,
            Intent(context, ReminderReceiver::class.java).setAction(action).putExtra(EXTRA_ID, id),
            FLAGS,
        )

    private fun alarm(context: Context) = context.getSystemService(AlarmManager::class.java)

    /** Where and how prayer times are worked out; kept current by HosApplication from Settings. */
    @Volatile var prayerConfig = PrayerConfig()

    data class PrayerConfig(
        val lat: Double = 23.8103, val lon: Double = 90.4125,
        val method: com.hos.app.core.prayer.PrayerMethod = com.hos.app.core.prayer.PrayerMethod.KARACHI, val hanafi: Boolean = true,
    ) {
        fun minuteOf(day: java.time.LocalDate, prayer: Int): Int =
            com.hos.app.core.prayer.PrayerTimes.minutes(day, lat, lon, ZoneId.systemDefault(), method, hanafi)[prayer.coerceIn(0, 4)]
    }

    /**
     * Next time this habit's reminder fires, or null if it has none. Bit 0 of reminderDays = Monday.
     * Prayer-linked habits use that day's prayer time plus their offset.
     */
    fun nextHabitTime(h: Habit, now: LocalDateTime = LocalDateTime.now()): LocalDateTime? {
        if (h.reminderMinute == null && h.prayer == null) return null
        if (h.isArchived || h.reminderDays and 127 == 0) return null
        for (i in 0..7) {
            val day = now.toLocalDate().plusDays(i.toLong())
            val minute = (h.prayer?.let { prayerConfig.minuteOf(day, it) + h.prayerOffset } ?: h.reminderMinute!!).coerceIn(0, 24 * 60 - 1)
            val at = LocalDateTime.of(day, LocalTime.of(minute / 60, minute % 60))
            val bit = 1 shl (day.dayOfWeek.value - 1)
            if (at.isAfter(now) && h.reminderDays and h.scheduleDays and bit != 0) return at
        }
        return null
    }

    fun scheduleHabit(context: Context, h: Habit) {
        val pi = receiverIntent(context, ACTION_HABIT, h.id, habitCode(h.id))
        val next = nextHabitTime(h)
        if (next == null) { alarm(context).cancel(pi); return }
        // Inexact (no exact-alarm permission); same trade-off as dhikr's ReminderScheduler.
        alarm(context).setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP, next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), pi,
        )
    }

    /** One extra reminder in an hour; separate from the habit's regular schedule. */
    fun snoozeHabit(context: Context, id: Long) {
        NotificationManagerCompat.from(context).cancel(habitCode(id))
        alarm(context).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + SNOOZE_MS,
            receiverIntent(context, ACTION_HABIT_SNOOZED, id, habitCode(id) + 7))
    }

    fun cancelHabit(context: Context, id: Long) =
        alarm(context).cancel(receiverIntent(context, ACTION_HABIT, id, habitCode(id)))

    fun scheduleTask(context: Context, t: Task) {
        val pi = receiverIntent(context, ACTION_TASK, t.id, taskCode(t.id))
        val at = t.remindAtMillis
        if (at == null || t.completedAt != null || at <= System.currentTimeMillis()) { alarm(context).cancel(pi); return }
        alarm(context).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    /** Next clean-time milestone (1 day, 1 week, 30 days…) for a quit tracker. */
    fun scheduleQuit(context: Context, q: com.hos.app.core.database.Quit) {
        val pi = receiverIntent(context, ACTION_QUIT_MILESTONE, q.id, quitCode(q.id))
        val at = com.hos.app.core.habits.QuitMath.nextMilestoneAt(q, System.currentTimeMillis())
        if (at == null) { alarm(context).cancel(pi); return }
        alarm(context).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    fun cancelQuit(context: Context, id: Long) = alarm(context).cancel(receiverIntent(context, ACTION_QUIT_MILESTONE, id, quitCode(id)))

    fun cancelTask(context: Context, id: Long) {
        alarm(context).cancel(receiverIntent(context, ACTION_TASK, id, taskCode(id)))
        NotificationManagerCompat.from(context).cancel(taskCode(id))
    }

    /** Recurring expenses: a reminder at 9:00 the day before [occurrence]. */
    fun scheduleBill(context: Context, r: RecurringTxn, occurrence: Long = r.nextMillis) {
        val pi = receiverIntent(context, ACTION_BILL, r.id, billCode(r.id))
        val at = Dates.startOfDay(Dates.dayOf(occurrence) - 1) + 9 * 3_600_000L
        val ended = r.endMillis != null && occurrence > r.endMillis
        if (r.type != TxnType.EXPENSE || ended || at <= System.currentTimeMillis()) { alarm(context).cancel(pi); return }
        alarm(context).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    fun cancelBill(context: Context, id: Long) = alarm(context).cancel(receiverIntent(context, ACTION_BILL, id, billCode(id)))

    /** Weekly review nudge: the evening before the week starts (e.g. Friday 19:00 when weeks start Saturday). */
    fun scheduleReview(context: Context, firstDayOfWeek: Int, enabled: Boolean) {
        val pi = receiverIntent(context, ACTION_REVIEW, 0, REVIEW_CODE)
        if (!enabled) { alarm(context).cancel(pi); return }
        val lastDay = java.time.DayOfWeek.of(firstDayOfWeek).minus(1)
        var at = LocalDateTime.now().with(java.time.temporal.TemporalAdjusters.nextOrSame(lastDay)).withHour(19).withMinute(0).withSecond(0).withNano(0)
        if (!at.isAfter(LocalDateTime.now())) at = at.plusWeeks(1)
        alarm(context).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), pi)
    }

    /** Debt due: 9:00 on the due day while it is still open. */
    fun scheduleDebt(context: Context, d: com.hos.app.core.database.Debt) {
        val pi = receiverIntent(context, ACTION_DEBT, d.id, debtCode(d.id))
        val due = d.dueEpochDay
        val at = due?.let { Dates.startOfDay(it) + 9 * 3_600_000L }
        if (at == null || d.settledAt != null || at <= System.currentTimeMillis()) { alarm(context).cancel(pi); return }
        alarm(context).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    fun cancelDebt(context: Context, id: Long) {
        alarm(context).cancel(receiverIntent(context, ACTION_DEBT, id, debtCode(id)))
        NotificationManagerCompat.from(context).cancel(debtCode(id))
    }

    /** Daily alarm at [minute] of day, or cancelled when [enabled] is false. */
    fun scheduleDaily(context: Context, action: String, code: Int, minute: Int, enabled: Boolean) {
        val pi = receiverIntent(context, action, 0, code)
        if (!enabled) { alarm(context).cancel(pi); return }
        var at = LocalDateTime.now().withHour(minute / 60).withMinute(minute % 60).withSecond(0).withNano(0)
        if (!at.isAfter(LocalDateTime.now())) at = at.plusDays(1)
        alarm(context).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), pi)
    }

    /** Like [showSimple], plus buttons that each open the app somewhere ([open] values as in MainActivity.EXTRA_OPEN). */
    @Suppress("MissingPermission")
    fun showWithOpens(context: Context, channel: String, code: Int, title: String, text: String, open: String, buttons: List<Pair<String, String>>) {
        if (!canPost(context)) return
        val b = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_notify).setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp(context, open)).setAutoCancel(true)
        buttons.forEach { (label, target) -> b.addAction(0, label, openApp(context, target, cancel = code)) }
        NotificationManagerCompat.from(context).notify(code, b.build())
    }

    /** Evening check-in with one-tap moods; tapping the body opens Home. */
    @Suppress("MissingPermission")
    fun showCheckIn(context: Context) {
        if (!canPost(context)) return
        val b = NotificationCompat.Builder(context, CH_DAILY)
            .setSmallIcon(R.drawable.ic_stat_notify).setContentTitle("How was today?").setContentText("Tap a mood, or open HOS to add a note")
            .setContentIntent(openApp(context, MainActivity.OPEN_HOME)).setAutoCancel(true)
        listOf(2 to "🙁 Bad", 3 to "😐 Okay", 4 to "🙂 Good").forEach { (mood, label) ->
            b.addAction(0, label, receiverIntent(context, ACTION_MOOD, mood.toLong(), CHECKIN_CODE * 10 + mood))
        }
        NotificationManagerCompat.from(context).notify(CHECKIN_CODE, b.build())
    }

    @Suppress("MissingPermission")
    fun showSimple(context: Context, channel: String, code: Int, title: String, text: String, open: String) {
        if (!canPost(context)) return
        val n = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openApp(context, open))
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(code, n)
    }

    fun canPost(context: Context): Boolean =
        (Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    /** [cancel]: notification to dismiss when opened from one of its buttons (buttons don't auto-cancel). */
    private fun openApp(context: Context, open: String, cancel: Int = 0): PendingIntent = PendingIntent.getActivity(
        context, open.hashCode() * 31 + cancel,
        Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN, open).putExtra(MainActivity.EXTRA_CANCEL, cancel)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        FLAGS,
    )

    @Suppress("MissingPermission")
    fun showHabit(context: Context, h: Habit, text: String? = null) {
        if (!canPost(context)) return
        val b = NotificationCompat.Builder(context, CH_HABITS)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(h.name)
            .setContentText(text ?: h.question.ifBlank { "Time for ${h.name}" })
            .setContentIntent(openApp(context, MainActivity.OPEN_HABITS))
            .setAutoCancel(true)
        if (h.kind == HabitKind.YES_NO) {
            b.addAction(0, "Done", receiverIntent(context, ACTION_HABIT_DONE, h.id, habitCode(h.id) + 5))
        }
        b.addAction(0, "Snooze 1 h", receiverIntent(context, ACTION_HABIT_SNOOZE, h.id, habitCode(h.id) + 6))
        NotificationManagerCompat.from(context).notify(habitCode(h.id), b.build())
    }

    @Suppress("MissingPermission")
    fun showTask(context: Context, t: Task) {
        if (!canPost(context)) return
        val n = NotificationCompat.Builder(context, CH_TASKS)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(t.title)
            .setContentText(t.notes.ifBlank { "Task reminder" })
            .setContentIntent(openApp(context, MainActivity.OPEN_TASKS))
            .addAction(0, "Complete", receiverIntent(context, ACTION_TASK_DONE, t.id, taskCode(t.id) + 5))
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(taskCode(t.id), n)
    }

    @Suppress("MissingPermission")
    fun showBudget(context: Context, budgetId: Long, title: String, text: String) {
        if (!canPost(context)) return
        val n = NotificationCompat.Builder(context, CH_BUDGET)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openApp(context, MainActivity.OPEN_BUDGET))
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(budgetCode(budgetId), n)
    }

    fun cancelNotification(context: Context, code: Int) = NotificationManagerCompat.from(context).cancel(code)
}
