package com.hos.app.core.money

import java.time.LocalDate

/**
 * Money months can start on payday instead of the 1st. A period is named after the month it starts in:
 * with start day 25, "November" runs 25 Nov – 24 Dec. Days past a short month's end clamp to its last day.
 */
object MoneyPeriod {
    /** First day (epoch day) of the period named by [month] (any date in that month). */
    fun start(month: LocalDate, startDay: Int): Long =
        month.withDayOfMonth(startDay.coerceIn(1, month.lengthOfMonth())).toEpochDay()

    /** Exclusive end: the next period's first day. */
    fun end(month: LocalDate, startDay: Int): Long = start(month.plusMonths(1), startDay)

    /** First of the month naming the period that contains [day]. */
    fun monthOf(day: Long, startDay: Int): LocalDate {
        val d = LocalDate.ofEpochDay(day)
        val m = d.withDayOfMonth(1)
        return if (day >= start(m, startDay)) m else m.minusMonths(1)
    }
}
