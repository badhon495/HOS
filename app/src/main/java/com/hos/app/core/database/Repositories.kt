package com.hos.app.core.database

import android.content.Context
import com.hos.app.core.datastore.PrefsRepository
import com.hos.app.core.habits.HabitMath
import com.hos.app.core.money.BudgetMath
import com.hos.app.core.money.Money
import com.hos.app.core.notifications.Reminders
import com.hos.app.core.time.Dates
import java.time.LocalDate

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

    /** Records [f] now; returns the new record's id (for Undo). */
    suspend fun addFavorite(f: Favorite, now: Long = System.currentTimeMillis()): Long = saveTxn(
        Txn(type = f.type, amountMinor = f.amountMinor, walletId = f.walletId, toWalletId = f.toWalletId,
            categoryId = f.categoryId, title = f.title, tags = f.tags, epochMillis = now),
    )

    suspend fun saveRecurring(r: RecurringTxn) {
        val id = dao.upsertRecurring(r)
        Reminders.scheduleBill(context, r.copy(id = if (r.id == 0L) id else r.id))
    }

    suspend fun deleteRecurring(r: RecurringTxn) {
        Reminders.cancelBill(context, r.id)
        dao.deleteRecurring(r)
    }

    suspend fun scheduleBills() = dao.allRecurring().forEach { Reminders.scheduleBill(context, it) }

    /** New debt; with a wallet, the money moves now (lent = out, borrowed = in). */
    suspend fun addDebt(d: Debt, walletId: Long?, at: Long = System.currentTimeMillis()) {
        val id = dao.upsertDebt(d)
        if (walletId != null) saveTxn(debtTxn(d, walletId, settling = false).copy(epochMillis = at))
        Reminders.scheduleDebt(context, d.copy(id = if (d.id == 0L) id else d.id))
    }

    suspend fun saveDebt(d: Debt) {
        dao.upsertDebt(d)
        Reminders.scheduleDebt(context, d)
    }

    suspend fun deleteDebt(d: Debt) {
        Reminders.cancelDebt(context, d.id)
        dao.deleteDebt(d)
    }

    /** Marks paid; with a wallet, whatever is still owed is recorded there. */
    suspend fun settleDebt(d: Debt, walletId: Long?) = repayDebt(d, d.remainingMinor, walletId)

    /** Records a (partial) repayment; the debt settles once the full amount is paid. */
    suspend fun repayDebt(d: Debt, amount: Long, walletId: Long?) {
        val paid = (d.paidMinor + amount).coerceAtMost(d.amountMinor)
        val updated = d.copy(paidMinor = paid, settledAt = if (paid >= d.amountMinor) System.currentTimeMillis() else null)
        dao.upsertDebt(updated)
        if (walletId != null && amount > 0) saveTxn(debtTxn(d.copy(amountMinor = amount), walletId, settling = true))
        Reminders.scheduleDebt(context, updated)
    }

    suspend fun scheduleDebts() = dao.openDebtsWithDue().forEach { Reminders.scheduleDebt(context, it) }

    private fun debtTxn(d: Debt, walletId: Long, settling: Boolean): Txn {
        val incoming = d.iOwe != settling // borrowing, or being paid back
        val title = when {
            !settling && d.iOwe -> "Borrowed from ${d.person}"
            !settling -> "Lent to ${d.person}"
            d.iOwe -> "Paid back ${d.person}"
            else -> "${d.person} paid back"
        }
        return Txn(type = if (incoming) TxnType.INCOME else TxnType.EXPENSE, amountMinor = d.amountMinor, walletId = walletId,
            title = title, tags = "debt", epochMillis = System.currentTimeMillis())
    }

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
                next = r.occurrenceAfter(next)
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
            val rows = dao.between(Dates.startOfDay(BudgetMath.loadFrom(b, cycle)), Dates.startOfDay(cycle.endDayExclusive))
            val spent = BudgetMath.cycleTotal(b, cycle, rows)
            val limit = BudgetMath.limit(b, cycle, rows)
            val level = when {
                spent >= limit -> 2
                b.alertPercent in 1..99 && spent * 100 >= limit * b.alertPercent -> 1
                else -> 0
            }
            val sent = if (b.lastAlertCycleStart == cycle.startDay) b.lastAlertLevel else 0
            if (level > sent) {
                if (s.budgetAlerts) {
                    val left = Money.format(limit - spent, s.currencySymbol, s.symbolAfter)
                    val (title, text) = if (level == 2) "${b.name}: over budget" to "Spent ${Money.format(spent, s.currencySymbol, s.symbolAfter)} of ${Money.format(limit, s.currencySymbol, s.symbolAfter)}"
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

const val MAX_FREEZES = 3

class HabitRepository(private val context: Context, val dao: HabitDao, private val moneyDao: MoneyDao) {

    suspend fun saveHabit(h: Habit): Long {
        val id = dao.upsertHabit(h)
        val saved = h.copy(id = if (h.id == 0L) id else h.id)
        Reminders.scheduleHabit(context, saved)
        return saved.id
    }

    suspend fun saveQuit(q: Quit): Long {
        val id = dao.upsertQuit(q).takeIf { q.id == 0L } ?: q.id
        Reminders.scheduleQuit(context, q.copy(id = id))
        return id
    }

    suspend fun deleteQuit(q: Quit) {
        Reminders.cancelQuit(context, q.id)
        dao.deleteQuit(q)
    }

    /** Logs the slip with the state before it, so [undoSlip] can put it back. */
    suspend fun slip(q: Quit, now: Long = System.currentTimeMillis()) {
        dao.upsertQuitEvent(QuitEvent(quitId = q.id, atMillis = now, kind = QuitEventKind.SLIP,
            prevStartMillis = q.startMillis, prevBestMillis = q.bestMillis, prevMovedMinor = q.movedMinor))
        saveQuit(com.hos.app.core.habits.QuitMath.relapse(q, now))
    }

    /** Undoes the most recent slip; false when there is none. */
    suspend fun undoSlip(quitId: Long): Boolean {
        val q = dao.quit(quitId) ?: return false
        val e = dao.lastSlip(quitId) ?: return false
        dao.deleteQuitEvent(e)
        saveQuit(q.copy(startMillis = e.prevStartMillis, bestMillis = e.prevBestMillis, movedMinor = e.prevMovedMinor, relapses = (q.relapses - 1).coerceAtLeast(0)))
        return true
    }

    suspend fun logUrge(quitId: Long, intensity: Int, feeling: String, place: String, now: Long = System.currentTimeMillis()) {
        dao.upsertQuitEvent(QuitEvent(quitId = quitId, atMillis = now, kind = QuitEventKind.URGE, intensity = intensity.coerceIn(1, 5),
            feeling = feeling.trim().take(40), place = place.trim().take(40)))
    }

    /** Moves this run's not-yet-moved savings from the first spending wallet into the first savings wallet. Returns the amount, or null. */
    suspend fun moveQuitSavings(q: Quit, now: Long = System.currentTimeMillis()): Long? {
        val amount = com.hos.app.core.habits.QuitMath.unmoved(q, now).takeIf { it > 0 } ?: return null
        val wallets = moneyDao.wallets().filter { !it.isArchived }
        val from = wallets.firstOrNull { it.kind == WalletKind.LIQUID } ?: return null
        val to = wallets.firstOrNull { it.kind == WalletKind.SAVINGS } ?: return null
        moneyDao.upsertTxn(Txn(type = TxnType.TRANSFER, amountMinor = amount, walletId = from.id, toWalletId = to.id,
            title = "Saved by quitting ${q.name}", tags = "quit", epochMillis = now))
        dao.upsertQuit(q.copy(movedMinor = q.movedMinor + amount))
        return amount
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
        if (dao.habit(habitId)?.let(HabitMath::isCounter) == true) return increment(habitId, day)
        val e = dao.entry(habitId, day)
        if (e?.value == EntryValue.YES_MANUAL) {
            if (e.notes.isBlank()) dao.deleteEntry(habitId, day) else dao.upsertEntry(e.copy(value = EntryValue.UNKNOWN))
        } else {
            dao.upsertEntry(HabitEntry(habitId, day, EntryValue.YES_MANUAL, e?.notes ?: "", at = System.currentTimeMillis()))
        }
        syncReward(habitId, day)
        nudgeStack(habitId, day)
    }

    suspend fun markDone(habitId: Long, day: Long) {
        val e = dao.entry(habitId, day)
        dao.upsertEntry(HabitEntry(habitId, day, EntryValue.YES_MANUAL, e?.notes ?: "", at = System.currentTimeMillis()))
        syncReward(habitId, day)
        nudgeStack(habitId, day)
    }

    /** Counter habits ("3 times a day"): one more for that day. */
    suspend fun increment(habitId: Long, day: Long) {
        val e = dao.entry(habitId, day)
        setEntry(habitId, day, maxOf(0, e?.value ?: 0) + 1000, e?.notes ?: "")
    }

    suspend fun setEntry(habitId: Long, day: Long, value: Int, notes: String) {
        if (value == EntryValue.UNKNOWN && notes.isBlank()) dao.deleteEntry(habitId, day)
        else dao.upsertEntry(HabitEntry(habitId, day, value, notes, at = System.currentTimeMillis()))
        syncReward(habitId, day)
        nudgeStack(habitId, day)
    }

    /**
     * Streak freezes: every 7-day streak earns one (at most [MAX_FREEZES]); a missed day right after a streak of
     * 7+ spends one and is recorded as a skip, so the streak survives. Checks the last few days (the app may not
     * have been opened every day). Daily habits only: for "3 times a week" habits a missed day isn't a break.
     */
    suspend fun applyFreezes(today: Long) {
        for (h0 in dao.activeHabits()) {
            if (h0.freqNum != h0.freqDen) continue
            var h = h0
            val entries = dao.entries(h.id)
            val stats = HabitMath.compute(h, entries, today)
            // Earn: one per completed 7-day block of the current streak.
            val streak = stats.currentStreak
            if (streak >= 7 && h.freezes < MAX_FREEZES && today - h.freezeEarnedDay >= 7) {
                h = h.copy(freezes = h.freezes + 1, freezeEarnedDay = today)
                dao.upsertHabit(h)
            }
            // Spend: yesterday and the day before, oldest first, if missed with no entry at all.
            for (day in (today - 2)..(today - 1)) {
                if (h.freezes <= 0) break
                if (dao.entry(h.id, day) != null || !HabitMath.isScheduled(h, day)) continue
                val before = HabitMath.compute(h, dao.entries(h.id), day - 1)
                if (before.completedAt(day - 1) && before.currentStreak >= 7) {
                    dao.upsertEntry(HabitEntry(h.id, day, EntryValue.SKIP, "Streak freeze", at = System.currentTimeMillis()))
                    h = h.copy(freezes = h.freezes - 1)
                    dao.upsertHabit(h)
                }
            }
        }
    }

    /** Habit stacking: finishing [habitId] today suggests the habits set to come after it. */
    suspend fun nudgeStack(habitId: Long, day: Long) {
        if (day != Dates.today()) return
        val h = dao.habit(habitId) ?: return
        if (!HabitMath.isDoneValue(h, dao.entry(habitId, day)?.value)) return
        dao.stackedAfter(habitId)
            .filter { next -> !HabitMath.isDoneValue(next, dao.entry(next.id, day)?.value) }
            .forEach { next -> Reminders.showHabit(context, next, "Next up after ${h.name}") }
    }

    /**
     * Savings reward: one transfer per done day, removed again if the day is un-done.
     * Skipped when a reward wallet is gone or archived, so a check-in never fails over money.
     */
    suspend fun syncReward(habitId: Long, day: Long) {
        val h = dao.habit(habitId) ?: return
        val from = Dates.startOfDay(day)
        val existing = moneyDao.rewardTxns(habitId, from, Dates.startOfDay(day + 1))
        val amount = h.rewardMinor
        val src = h.rewardFromWalletId
        val dst = h.rewardToWalletId
        val wanted = amount != null && amount > 0 && src != null && dst != null && src != dst &&
            HabitMath.isDoneValue(h, dao.entry(habitId, day)?.value)
        when {
            wanted && existing.isEmpty() -> {
                if (moneyDao.activeWalletCount(src!!) == 0 || moneyDao.activeWalletCount(dst!!) == 0) return
                moneyDao.upsertTxn(
                    Txn(type = TxnType.TRANSFER, amountMinor = amount!!, walletId = src, toWalletId = dst, title = "${h.name} reward",
                        tags = "habit", epochMillis = from + 12 * 3_600_000L, rewardHabitId = habitId),
                )
            }
            !wanted && existing.isNotEmpty() -> moneyDao.deleteTxns(existing)
        }
    }

    suspend fun isDoneToday(h: Habit, today: Long): Boolean =
        HabitMath.compute(h, dao.entries(h.id), today).doneToday
}

data class QuickAdd(
    val title: String,
    val priority: Int,
    val dueEpochDay: Long?,
    val tags: String,
    val dueMinute: Int? = null,
    val repeatUnit: Int? = null,
    val repeatEvery: Int = 1,
    val startEpochDay: Long? = null,
)

class TaskRepository(
    private val context: Context,
    val dao: TaskDao,
    private val moneyDao: MoneyDao,
    private val habitDao: HabitDao,
    private val prefs: PrefsRepository,
) {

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
        recordTaskMoney(t, now)
        val next = nextOccurrence(t, Dates.dayOf(now)) ?: return null
        return save(next)
    }

    /**
     * A task with a cost records that expense (linked to its habit's life goal); with fun money on,
     * a completed (planned) task also moves the reward. Missing or archived wallets skip quietly.
     */
    private suspend fun recordTaskMoney(t: Task, now: Long) {
        if (moneyDao.taskLinkedTxns(t.id).isNotEmpty()) return // already recorded (double tap, notification + app)
        val cost = t.costMinor
        if (cost != null && cost > 0) {
            val wallet = t.costWalletId?.takeIf { moneyDao.activeWalletCount(it) > 0 }
                ?: moneyDao.wallets().firstOrNull { !it.isArchived && it.kind == WalletKind.LIQUID }?.id
            if (wallet != null) {
                val goal = t.habitId?.let { habitDao.habit(it)?.goalId }
                moneyDao.upsertTxn(Txn(type = TxnType.EXPENSE, amountMinor = cost, walletId = wallet, categoryId = t.costCategoryId,
                    title = t.title, tags = t.tags, epochMillis = now, goalId = goal, costTaskId = t.id))
            }
        }
        val s = prefs.current()
        val planned = s.planDay == Dates.dayOf(now) && t.id in com.hos.app.core.money.BudgetMath.ids(s.planTasks)
        if (s.funReward && s.on(com.hos.app.core.datastore.Feature.FUN_MONEY) && s.funPerTaskMinor > 0 && t.parentId == null && (!s.funOnlyPlanned || planned) &&
            s.funFromWalletId != s.funToWalletId &&
            moneyDao.activeWalletCount(s.funFromWalletId) > 0 && moneyDao.activeWalletCount(s.funToWalletId) > 0
        ) {
            moneyDao.upsertTxn(Txn(type = TxnType.TRANSFER, amountMinor = s.funPerTaskMinor, walletId = s.funFromWalletId,
                toWalletId = s.funToWalletId, title = "Fun money · ${t.title}", tags = "fun", epochMillis = now, rewardTaskId = t.id))
        }
    }

    /** Stops the running focus timer, adding the elapsed minutes (at least 1) to its task. */
    suspend fun stopFocus(prefs: PrefsRepository, now: Long = System.currentTimeMillis()) {
        val s = prefs.current()
        if (s.focusTaskId == 0L) return
        val minutes = ((now - s.focusStartedAt) / 60_000L).toInt().coerceAtLeast(1)
        dao.addSpent(s.focusTaskId, minutes)
        prefs.startFocus(0L, 0L)
    }

    /** Starts timing [taskId]; a timer already running on another task is logged first. */
    suspend fun startFocus(prefs: PrefsRepository, taskId: Long) {
        stopFocus(prefs)
        prefs.startFocus(taskId, System.currentTimeMillis())
    }

    suspend fun uncomplete(t: Task) {
        dao.setCompleted(t.id, null)
        // Undo whatever completing it recorded (its cost and any fun money).
        moneyDao.taskLinkedTxns(t.id).takeIf { it.isNotEmpty() }?.let { moneyDao.deleteTxns(it) }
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
                startEpochDay = t.startEpochDay?.let { it + shiftDays },
            )
        }

        private val weekdays = mapOf(
            "monday" to 1, "mon" to 1, "tuesday" to 2, "tue" to 2, "tues" to 2, "wednesday" to 3,
            "thursday" to 4, "thu" to 4, "thur" to 4, "thurs" to 4, "friday" to 5, "fri" to 5, "saturday" to 6, "sunday" to 7,
        ) // "wed", "sat", "sun" left out: too often real words in a title
        private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
        private val timeRx = Regex("""(\d{1,2})(?::(\d{2}))?(am|pm)|(\d{1,2}):(\d{2})""")
        private val slashDateRx = Regex("""(\d{1,2})/(\d{1,2})(?:/(\d{2,4}))?""")

        private fun unitOf(w: String?): Int? = when (w?.removeSuffix("s")) {
            "day", "d" -> PeriodUnit.DAY
            "week", "w", "wk" -> PeriodUnit.WEEK
            "month", "mo" -> PeriodUnit.MONTH
            "year", "y", "yr" -> PeriodUnit.YEAR
            else -> null
        }

        private fun month(w: String?): Int? =
            w?.takeIf { it.length >= 3 }?.let { m -> months.indexOfFirst { m.startsWith(it) && it.startsWith(m.take(3)) } }?.takeIf { it >= 0 }?.plus(1)

        private fun minuteOf(w: String): Int? {
            val m = timeRx.matchEntire(w) ?: return null
            val g = m.groupValues
            return if (g[3].isNotEmpty()) {
                val h = g[1].toInt(); val min = g[2].ifEmpty { "0" }.toInt()
                if (h !in 1..12 || min > 59) null else (h % 12 + if (g[3] == "pm") 12 else 0) * 60 + min
            } else {
                val h = g[4].toInt(); val min = g[5].toInt()
                if (h > 23 || min > 59) null else h * 60 + min
            }
        }

        /** Day/month without a year: this year, or next year if already past. */
        private fun dayMonth(today: LocalDate, day: Int, month: Int, year: Int?): Long? = runCatching {
            val y = year?.let { if (it < 100) 2000 + it else it }
            var d = LocalDate.of(y ?: today.year, month, day)
            if (y == null && d.isBefore(today)) d = d.plusYears(1)
            d.toEpochDay()
        }.getOrNull()

        /**
         * "Pay rent every month 1/12 9am !1 #home" → title, P1, due, time, repeat, tag.
         * Understands today/tomorrow, weekdays, next <weekday|week|month>, in N days/weeks/months,
         * 25/12, dec 25, 3pm, 15:30, at 5pm, daily/weekly/monthly/yearly, every [N] <unit|weekday>,
         * start/starts/starting [from|on] <date> (only when a date follows, so "Start gym" stays a title).
         */
        fun parseQuickAdd(input: String, today: Long): QuickAdd {
            val words = input.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            val lower = words.map { it.lowercase().trimEnd(',', '.') }
            val used = BooleanArray(words.size)
            val date = LocalDate.ofEpochDay(today)
            var priority = 4
            var due: Long? = null
            var minute: Int? = null
            var unit: Int? = null
            var every = 1
            var start: Long? = null
            val tags = ArrayList<String>()
            fun weekdayFrom(name: String?, strictlyAfter: Boolean): Long? = weekdays[name]?.let { dow ->
                val adj = if (strictlyAfter) java.time.temporal.TemporalAdjusters.next(java.time.DayOfWeek.of(dow))
                else java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.of(dow))
                date.with(adj).toEpochDay()
            }
            /** The date starting at word [j] and how many words it uses, or null. */
            fun dateAt(j: Int): Pair<Long, Int>? {
                val w = lower.getOrNull(j) ?: return null
                val n = lower.getOrNull(j + 1)
                val n2 = lower.getOrNull(j + 2)
                return when {
                    w == "today" || w == "tod" -> today to 1
                    w == "tomorrow" || w == "tmr" || w == "tmrw" -> today + 1 to 1
                    w == "next" && weekdays[n] != null -> weekdayFrom(n, true)!! to 2
                    w == "next" && n == "week" -> today + 7 to 2
                    w == "next" && n == "month" -> date.plusMonths(1).toEpochDay() to 2
                    w == "in" && n?.toIntOrNull() != null && unitOf(n2) != null -> Dates.plus(today, unitOf(n2)!!, n.toLong()) to 3
                    weekdays[w] != null -> weekdayFrom(w, false)!! to 1
                    slashDateRx.matches(w) -> slashDateRx.matchEntire(w)!!.groupValues.let { g -> dayMonth(date, g[1].toInt(), g[2].toInt(), g[3].toIntOrNull()) }?.let { it to 1 }
                    month(w) != null && n?.toIntOrNull() != null -> dayMonth(date, n.toInt(), month(w)!!, null)?.let { it to 2 }
                    w.toIntOrNull() != null && month(n) != null -> dayMonth(date, w.toInt(), month(n)!!, null)?.let { it to 2 }
                    else -> null
                }
            }
            var i = 0
            while (i < words.size) {
                val w = lower[i]
                val n = lower.getOrNull(i + 1)
                val n2 = lower.getOrNull(i + 2)
                fun take(k: Int) { for (j in i until i + k) used[j] = true; i += k }
                val skip = if (n == "from" || n == "on") 2 else 1
                when {
                    w.matches(Regex("![1-4]")) -> { priority = w[1].digitToInt(); take(1) }
                    w.startsWith("#") && w.length > 1 -> { tags += words[i].substring(1).trimEnd(',', '.'); take(1) }
                    (w == "start" || w == "starts" || w == "starting") && dateAt(i + skip) != null -> {
                        val (d, k) = dateAt(i + skip)!!
                        start = d; take(skip + k)
                    }
                    w == "daily" -> { unit = PeriodUnit.DAY; take(1) }
                    w == "weekly" -> { unit = PeriodUnit.WEEK; take(1) }
                    w == "monthly" -> { unit = PeriodUnit.MONTH; take(1) }
                    w == "yearly" -> { unit = PeriodUnit.YEAR; take(1) }
                    w == "every" && n?.toIntOrNull() != null && unitOf(n2) != null -> { every = n.toInt().coerceAtLeast(1); unit = unitOf(n2); take(3) }
                    w == "every" && unitOf(n) != null -> { unit = unitOf(n); take(2) }
                    w == "every" && weekdays[n] != null -> { unit = PeriodUnit.WEEK; due = weekdayFrom(n, false); take(2) }
                    w == "at" && n != null && minuteOf(n) != null -> { minute = minuteOf(n); take(2) }
                    minuteOf(w) != null -> { minute = minuteOf(w); take(1) }
                    else -> dateAt(i)?.let { (d, k) -> due = d; take(k) } ?: i++
                }
            }
            // A time or a repeat with no date means starting today (or on the start day).
            if (due == null && (minute != null || unit != null)) due = start ?: today
            // Due before the start makes no sense: the due date moves to the start, as in the editor.
            if (start != null && due != null) due = maxOf(due!!, start!!)
            val title = words.filterIndexed { j, _ -> !used[j] }.joinToString(" ")
            return QuickAdd(title, priority, due, tags.joinToString(","), minute, unit, every, start)
        }
    }
}
