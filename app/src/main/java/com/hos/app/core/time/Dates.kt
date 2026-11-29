package com.hos.app.core.time

import com.hos.app.core.database.PeriodUnit
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

object Dates {
    val zone: ZoneId get() = ZoneId.systemDefault()

    fun today(): Long = LocalDate.now().toEpochDay()
    fun date(day: Long): LocalDate = LocalDate.ofEpochDay(day)
    fun dayOf(millis: Long): Long = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().toEpochDay()
    fun startOfDay(day: Long): Long = date(day).atStartOfDay(zone).toInstant().toEpochMilli()
    fun millis(day: Long, minute: Int): Long =
        LocalDateTime.of(date(day), LocalTime.of(minute / 60, minute % 60)).atZone(zone).toInstant().toEpochMilli()
    fun minuteOfDay(millis: Long): Int = Instant.ofEpochMilli(millis).atZone(zone).let { it.hour * 60 + it.minute }

    /** [day] advanced by [count] periods. Monthly/yearly steps clamp to month end (Jan 31 + 1 month = Feb 28). */
    fun plus(day: Long, unit: Int, count: Long): Long {
        val d = date(day)
        return when (unit) {
            PeriodUnit.DAY -> d.plusDays(count)
            PeriodUnit.WEEK -> d.plusWeeks(count)
            PeriodUnit.MONTH -> d.plusMonths(count)
            else -> d.plusYears(count)
        }.toEpochDay()
    }

    private val dayFmt = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.US)
    private val dayYearFmt = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US)
    private val monthFmt = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.US)

    fun relativeDay(day: Long): String {
        val t = today()
        return when (day) {
            t -> "Today"
            t + 1 -> "Tomorrow"
            t - 1 -> "Yesterday"
            else -> if (date(day).year == LocalDate.now().year) dayFmt.format(date(day)) else dayYearFmt.format(date(day))
        }
    }

    fun shortDate(day: Long): String = dayYearFmt.format(date(day))
    fun month(day: Long): String = monthFmt.format(date(day))
    fun weekdayLetter(day: Long): String = date(day).dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.US)
    fun time(minute: Int): String = "%d:%02d %s".format(
        ((minute / 60) + 11) % 12 + 1, minute % 60, if (minute < 720) "AM" else "PM",
    )

    fun unitName(unit: Int, every: Int): String {
        val base = when (unit) { PeriodUnit.DAY -> "day"; PeriodUnit.WEEK -> "week"; PeriodUnit.MONTH -> "month"; else -> "year" }
        return if (every == 1) "Every $base" else "Every $every ${base}s"
    }
}
