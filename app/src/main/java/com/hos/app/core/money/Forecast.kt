package com.hos.app.core.money

import com.hos.app.core.database.RecurringTxn
import com.hos.app.core.database.TxnType
import com.hos.app.core.database.occurrenceAfter
import com.hos.app.core.time.Dates

/**
 * Until payday: [safePerDay] = (available − bills before payday) ÷ days left, never negative.
 * [endBalance] projects available money the day before payday (usual spending + recurring records).
 * [shortOn]/[lowest] mark the first day the projection drops below zero, if it does.
 */
data class Forecast(
    val daysLeft: Long,
    val billsDue: Long,
    val safePerDay: Long,
    val endBalance: Long,
    val shortOn: Long?,
    val lowest: Long,
)

object Forecasts {
    /** [today] .. [paydayExclusive): days still to fund. [usualDaily]: typical everyday (non-recurring) spending. */
    fun compute(available: Long, today: Long, paydayExclusive: Long, recurring: List<RecurringTxn>, usualDaily: Long): Forecast {
        val days = (paydayExclusive - today).coerceAtLeast(1)
        val end = Dates.startOfDay(today + days)
        val byDay = HashMap<Long, Long>()
        var bills = 0L
        recurring.filter { it.type != TxnType.TRANSFER }.forEach { r ->
            var next = r.nextMillis
            var guard = 0
            while (next < end && (r.endMillis == null || next <= r.endMillis) && guard++ < 400) {
                val day = Dates.dayOf(next)
                if (day >= today) {
                    val delta = if (r.type == TxnType.INCOME) r.amountMinor else -r.amountMinor
                    byDay[day] = (byDay[day] ?: 0) + delta
                    if (r.type == TxnType.EXPENSE) bills += r.amountMinor
                }
                next = r.occurrenceAfter(next)
            }
        }
        var balance = available
        var lowest = available
        var shortOn: Long? = null
        for (d in today until today + days) {
            balance += (byDay[d] ?: 0) - usualDaily
            if (balance < lowest) lowest = balance
            if (balance < 0 && shortOn == null) shortOn = d
        }
        return Forecast(days, bills, ((available - bills) / days).coerceAtLeast(0), balance, shortOn, lowest)
    }
}
