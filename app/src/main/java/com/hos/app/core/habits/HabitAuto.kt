package com.hos.app.core.habits

import com.hos.app.core.database.EntryValue
import com.hos.app.core.database.Habit
import com.hos.app.core.database.HabitRepository
import com.hos.app.core.database.MoneyDao
import com.hos.app.core.database.TxnRow
import com.hos.app.core.database.TxnType
import com.hos.app.core.database.WalletKind
import com.hos.app.core.time.Dates
import kotlin.math.roundToLong

/** Habits that tick themselves from money records. */
object AutoRule {
    /** Done on days with no expense in [Habit.autoCategoryId] (e.g. "No eating out"). */
    const val NO_SPEND_CATEGORY = 1
    /** Done on days money goes into a savings wallet. */
    const val SAVE = 2
    /** Done on days total spending stays at or under [Habit.autoAmountMinor]. */
    const val SPEND_UNDER = 3

    val labels = listOf("Off", "No spending in a category", "Money into savings", "Spend under an amount")

    /**
     * true = done, false = missed, null = not known yet (today can still go either way).
     * [rows]: that day's records; [savings]: savings wallet ids.
     */
    fun evaluate(h: Habit, rows: List<TxnRow>, savings: Set<Long>, isToday: Boolean): Boolean? {
        fun spent(r: TxnRow) = (r.txn.amountMinor * r.walletRate).roundToLong()
        return when (h.autoRule) {
            NO_SPEND_CATEGORY -> {
                val hit = rows.any { it.txn.type == TxnType.EXPENSE && it.txn.categoryId == h.autoCategoryId }
                if (hit) false else if (isToday) null else true
            }
            SAVE -> {
                val saved = rows.any { (it.txn.type == TxnType.TRANSFER && it.txn.toWalletId in savings) || (it.txn.type == TxnType.INCOME && it.txn.walletId in savings) }
                if (saved) true else if (isToday) null else false
            }
            SPEND_UNDER -> {
                val total = rows.filter { it.txn.type == TxnType.EXPENSE }.sumOf(::spent)
                if (total > (h.autoAmountMinor ?: 0)) false else if (isToday) null else true
            }
            else -> null
        }
    }

    private const val BACKFILL_DAYS = 7

    /** Re-checks the last week for every auto habit; skipped days are left alone. */
    suspend fun sync(habits: HabitRepository, money: MoneyDao) {
        val auto = habits.dao.autoHabits().filter { it.kind == com.hos.app.core.database.HabitKind.YES_NO }
        if (auto.isEmpty()) return
        val today = Dates.today()
        val from = today - BACKFILL_DAYS
        val rows = money.between(Dates.startOfDay(from), Dates.startOfDay(today + 1)).groupBy { Dates.dayOf(it.txn.epochMillis) }
        val savings = money.wallets().filter { it.kind == WalletKind.SAVINGS }.map { it.id }.toSet()
        for (h in auto) for (day in from..today) {
            val done = evaluate(h, rows[day].orEmpty(), savings, day == today) ?: continue
            val e = habits.dao.entry(h.id, day)
            if (e?.value == EntryValue.SKIP) continue
            val want = if (done) EntryValue.YES_MANUAL else EntryValue.NO
            if (e?.value != want) habits.setEntry(h.id, day, want, e?.notes.orEmpty())
        }
    }
}
