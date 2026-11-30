package com.hos.app.core.money

import com.hos.app.core.database.Budget
import com.hos.app.core.database.BudgetType
import com.hos.app.core.database.TxnRow
import com.hos.app.core.database.TxnType
import com.hos.app.core.time.Dates
import kotlin.math.roundToLong

/** Half-open day range [startDay, endDayExclusive). */
data class Cycle(val startDay: Long, val endDayExclusive: Long) {
    val lastDay: Long get() = endDayExclusive - 1
    val length: Long get() = endDayExclusive - startDay
}

object BudgetMath {
    /**
     * How much to put into a savings goal each month to reach [goal] by [deadline].
     * Null when already reached or the deadline has passed; whole remaining amount in the final month.
     */
    fun savingsPerMonth(goal: Long, saved: Long, today: Long, deadline: Long): Long? {
        val left = goal - saved
        if (left <= 0 || deadline < today) return null
        val months = java.time.Period.between(Dates.date(today), Dates.date(deadline)).toTotalMonths().coerceAtLeast(0) + 1
        return (left + months - 1) / months
    }


    /** What a repeating amount costs per month on average (a year = 12 months, 365.25 days). */
    fun monthlyEquivalent(amount: Long, unit: Int, every: Int): Long {
        val n = every.coerceAtLeast(1).toDouble()
        val perMonth = when (unit) {
            com.hos.app.core.database.PeriodUnit.DAY -> amount * 365.25 / 12 / n
            com.hos.app.core.database.PeriodUnit.WEEK -> amount * 365.25 / 7 / 12 / n
            com.hos.app.core.database.PeriodUnit.MONTH -> amount / n
            else -> amount / 12.0 / n
        }
        return perMonth.roundToLong()
    }

    fun ids(csv: String): Set<Long> = csv.split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()
    fun tags(csv: String): Set<String> = csv.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    /** Cycle containing [refDay], or the cycle [offset] periods away from it. Null before the start / after a one-off ends. */
    fun cycle(b: Budget, refDay: Long, offset: Int = 0): Cycle? {
        val unit = b.unit
        if (unit == null) {
            val end = (b.endEpochDay ?: b.startEpochDay) + 1
            return if (offset == 0) Cycle(b.startEpochDay, end) else null
        }
        if (refDay < b.startEpochDay) return null
        val every = b.every.coerceAtLeast(1).toLong()
        // Always step from the start date (not from the previous cycle) so
        // month-end clamping doesn't drift: 31 Jan, 28 Feb, 31 Mar.
        var k = 0L
        while (Dates.plus(b.startEpochDay, unit, (k + 1) * every) <= refDay) k++
        k += offset
        if (k < 0) return null
        return Cycle(Dates.plus(b.startEpochDay, unit, k * every), Dates.plus(b.startEpochDay, unit, (k + 1) * every))
    }

    /**
     * Signed contribution of [row] to [b], in main-currency minor units.
     * Expense budgets: spending counts positive. Saving budgets: income adds,
     * expenses subtract, and a transfer counts only when it crosses the
     * budget's wallet set.
     */
    fun contribution(b: Budget, row: TxnRow): Long {
        val t = row.txn
        val wallets = ids(b.walletIds)
        val value = (t.amountMinor * row.walletRate).roundToLong()
        if (t.type == TxnType.TRANSFER) {
            if (b.type != BudgetType.SAVING || wallets.isEmpty()) return 0
            val fromIn = t.walletId in wallets
            val toIn = t.toWalletId in wallets
            return when {
                fromIn && !toIn -> -value
                toIn && !fromIn -> value
                else -> 0
            }
        }
        if (wallets.isNotEmpty() && t.walletId !in wallets) return 0
        val cats = ids(b.categoryIds)
        if (cats.isNotEmpty() && t.categoryId !in cats) return 0
        val wanted = tags(b.tags)
        if (wanted.isNotEmpty() && tags(t.tags).none { it in wanted }) return 0
        return when (b.type) {
            BudgetType.EXPENSE -> if (t.type == TxnType.EXPENSE) value else 0
            else -> if (t.type == TxnType.INCOME) value else -value
        }
    }

    fun total(b: Budget, rows: List<TxnRow>): Long = rows.sumOf { contribution(b, it) }

    /** First day to load so rollover budgets also see the previous cycle. */
    fun loadFrom(b: Budget, cycle: Cycle): Long =
        if (b.rollover) cycle(b, cycle.startDay - 1)?.startDay ?: cycle.startDay else cycle.startDay

    /**
     * This cycle's limit. With rollover, last cycle's leftover is added (or its overspend taken off),
     * never going below zero. [rows] must start at [loadFrom].
     * shortcut: carries one cycle only, not a running balance across many; upgrade if users ask for long chains.
     */
    fun limit(b: Budget, cycle: Cycle, rows: List<TxnRow>): Long {
        val prev = if (b.rollover) cycle(b, cycle.startDay - 1) else null
        if (prev == null || prev.startDay >= cycle.startDay) return b.targetMinor
        val prevEnd = Dates.startOfDay(cycle.startDay)
        val prevTotal = total(b, rows.filter { it.txn.epochMillis < prevEnd })
        return (b.targetMinor + (b.targetMinor - prevTotal)).coerceAtLeast(0)
    }

    /** Total for [cycle] only, ignoring earlier rows loaded for [limit]. */
    fun cycleTotal(b: Budget, cycle: Cycle, rows: List<TxnRow>): Long {
        val start = Dates.startOfDay(cycle.startDay)
        return total(b, rows.filter { it.txn.epochMillis >= start })
    }

    /** Remaining amount spread over the days left in the cycle (including today); 0 when over. */
    fun safePerDay(target: Long, spent: Long, cycle: Cycle, today: Long): Long {
        val daysLeft = (cycle.endDayExclusive - today).coerceAtLeast(1)
        return ((target - spent).coerceAtLeast(0)) / daysLeft
    }
}
