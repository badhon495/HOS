package com.hos.app.core.database

import android.content.Context
import com.hos.app.core.datastore.PrefsRepository
import com.hos.app.core.habits.HabitMath
import com.hos.app.core.money.BudgetMath
import com.hos.app.core.money.Money
import com.hos.app.core.notifications.Reminders
import com.hos.app.core.time.Dates

class MoneyRepository(
    private val context: Context,
    val dao: MoneyDao,
    private val prefs: PrefsRepository,
) {
    suspend fun saveTxn(t: Txn): Long {
        val id = dao.upsertTxn(t)
        checkBudgetAlerts()
        return id
    }

    suspend fun deleteTxns(ids: List<Long>) = dao.deleteTxns(ids)

    /** Wallet with transactions can't be deleted (FK RESTRICT) — archive instead. */
    suspend fun deleteWalletIfUnused(w: Wallet): Boolean {
        if (dao.txnCountForWallet(w.id) > 0) return false
        dao.deleteWallet(w)
        return true
    }

    /** Materialises every recurring occurrence up to now. Runs at startup; no background job. */
    suspend fun generateRecurring(now: Long = System.currentTimeMillis()) {
        val due = dao.dueRecurring(now)
        if (due.isEmpty()) return
        val generated = ArrayList<Txn>()
        val updated = due.map { r ->
            var next = r.nextMillis
            var guard = 0
            while (next <= now && (r.endMillis == null || next <= r.endMillis) && guard++ < 1000) {
                generated += Txn(
                    type = r.type, amountMinor = r.amountMinor, walletId = r.walletId, toWalletId = r.toWalletId,
                    categoryId = r.categoryId, title = r.title, note = r.note, tags = r.tags,
                    epochMillis = next, recurringId = r.id,
                )
                val day = Dates.dayOf(next)
                next = Dates.startOfDay(Dates.plus(day, r.unit, r.every.toLong())) + (next - Dates.startOfDay(day))
            }
            r.copy(nextMillis = next)
        }
        dao.applyRecurring(generated, updated)
    }

    suspend fun checkBudgetAlerts() {
        val s = prefs.current()
        val today = Dates.today()
        for (b in dao.activeBudgets()) {
            if (b.type != BudgetType.EXPENSE || b.targetMinor <= 0) continue
            val cycle = BudgetMath.cycle(b, today) ?: continue
            val spent = BudgetMath.total(b, dao.between(Dates.startOfDay(cycle.startDay), Dates.startOfDay(cycle.endDayExclusive)))
            val level = when {
                spent >= b.targetMinor -> 2
                b.alertPercent in 1..99 && spent * 100 >= b.targetMinor * b.alertPercent -> 1
                else -> 0
            }
            val sent = if (b.lastAlertCycleStart == cycle.startDay) b.lastAlertLevel else 0
            if (level > sent) {
                if (s.budgetAlerts) {
                    val left = Money.format(b.targetMinor - spent, s.currencySymbol, s.symbolAfter)
                    val (title, text) = if (level == 2) "${b.name}: over budget" to "Spent ${Money.format(spent, s.currencySymbol, s.symbolAfter)} of ${Money.format(b.targetMinor, s.currencySymbol, s.symbolAfter)}"
                    else "${b.name}: ${b.alertPercent}% used" to "$left left this cycle"
                    Reminders.showBudget(context, b.id, title, text)
                }
                dao.upsertBudget(b.copy(lastAlertLevel = level, lastAlertCycleStart = cycle.startDay))
            } else if (b.lastAlertCycleStart != cycle.startDay || level < sent) {
                // New cycle, or spending dropped (record deleted): allow alerts again.
                dao.upsertBudget(b.copy(lastAlertLevel = level, lastAlertCycleStart = cycle.startDay))
            }
        }
    }
}

class HabitRepository(private val context: Context, val dao: HabitDao) {

    suspend fun saveHabit(h: Habit): Long {
        val id = dao.upsertHabit(h)
        val saved = h.copy(id = if (h.id == 0L) id else h.id)
        Reminders.scheduleHabit(context, saved)
        return saved.id
    }

    suspend fun deleteHabit(h: Habit) {
        Reminders.cancelHabit(context, h.id)
        dao.deleteHabit(h)
    }

    /** Goals with habits can't be deleted (FK RESTRICT); archive or move habits first. */
    suspend fun deleteGoalIfEmpty(g: LifeGoal): Boolean {
        if (dao.habitCountForGoal(g.id) > 0) return false
        dao.deleteGoal(g)
        return true
    }

    /** Tap on a yes/no habit: done ↔ not done. */
    suspend fun toggle(habitId: Long, day: Long) {
        val e = dao.entry(habitId, day)
        if (e?.value == EntryValue.YES_MANUAL) {
            if (e.notes.isBlank()) dao.deleteEntry(habitId, day) else dao.upsertEntry(e.copy(value = EntryValue.UNKNOWN))
        } else {
            dao.upsertEntry(HabitEntry(habitId, day, EntryValue.YES_MANUAL, e?.notes ?: ""))
        }
    }

    suspend fun markDone(habitId: Long, day: Long) {
        val e = dao.entry(habitId, day)
        dao.upsertEntry(HabitEntry(habitId, day, EntryValue.YES_MANUAL, e?.notes ?: ""))
    }

    suspend fun setEntry(habitId: Long, day: Long, value: Int, notes: String) {
        if (value == EntryValue.UNKNOWN && notes.isBlank()) dao.deleteEntry(habitId, day)
        else dao.upsertEntry(HabitEntry(habitId, day, value, notes))
    }

    suspend fun isDoneToday(h: Habit, today: Long): Boolean =
        HabitMath.compute(h, dao.entries(h.id), today).doneToday
}

data class QuickAdd(val title: String, val priority: Int, val dueEpochDay: Long?, val tags: String)

class TaskRepository(private val context: Context, val dao: TaskDao) {

    suspend fun save(t: Task): Long {
        val id = dao.upsertTask(t)
        val saved = t.copy(id = if (t.id == 0L) id else t.id)
        Reminders.scheduleTask(context, saved)
        return saved.id
    }

    suspend fun delete(t: Task) {
        Reminders.cancelTask(context, t.id)
        dao.deleteTask(t)
    }

    /** Completes [t]; a repeating task spawns its next occurrence. Returns the spawned task id, if any. */
    suspend fun complete(t: Task, now: Long = System.currentTimeMillis()): Long? {
        dao.setCompleted(t.id, now)
        Reminders.cancelTask(context, t.id)
        val next = nextOccurrence(t, Dates.dayOf(now)) ?: return null
        return save(next)
    }

    suspend fun uncomplete(t: Task) {
        dao.setCompleted(t.id, null)
        Reminders.scheduleTask(context, t.copy(completedAt = null))
    }

    companion object {
        fun nextOccurrence(t: Task, today: Long): Task? {
            val unit = t.repeatUnit ?: return null
            val base = if (t.repeatFromCompletion) today else (t.dueEpochDay ?: today)
            val nextDue = Dates.plus(base, unit, t.repeatEvery.coerceAtLeast(1).toLong())
            val shiftDays = nextDue - (t.dueEpochDay ?: nextDue)
            return t.copy(
                id = 0, completedAt = null, dueEpochDay = nextDue, createdAt = System.currentTimeMillis(),
                remindAtMillis = t.remindAtMillis?.let { it + shiftDays * 86_400_000L },
            )
        }

        /** "Pay rent tomorrow !1 #home" → title, P1, due tomorrow, tag home. */
        fun parseQuickAdd(input: String, today: Long): QuickAdd {
            var priority = 4
            var due: Long? = null
            val tags = ArrayList<String>()
            val words = ArrayList<String>()
            for (w in input.trim().split(Regex("\\s+"))) {
                val lower = w.lowercase()
                when {
                    lower.matches(Regex("![1-4]")) -> priority = lower[1].digitToInt()
                    lower.startsWith("#") && lower.length > 1 -> tags += w.substring(1).replace(",", "")
                    lower == "today" -> due = today
                    lower == "tomorrow" || lower == "tmr" -> due = today + 1
                    w.isNotEmpty() -> words += w
                }
            }
            return QuickAdd(words.joinToString(" "), priority, due, tags.joinToString(","))
        }
    }
}
