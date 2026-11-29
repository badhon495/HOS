package com.hos.app.core.habits

import com.hos.app.core.database.Challenge
import com.hos.app.core.database.ChallengeKind
import com.hos.app.core.database.HabitEntry
import com.hos.app.core.database.Quit
import com.hos.app.core.database.QuitEvent
import com.hos.app.core.time.Dates
import kotlin.math.max

object QuitMath {
    private const val DAY_MS = 86_400_000L

    fun cleanMillis(q: Quit, now: Long) = (now - q.startMillis).coerceAtLeast(0)
    fun cleanDays(q: Quit, now: Long) = cleanMillis(q, now) / DAY_MS
    fun best(q: Quit, now: Long) = max(q.bestMillis, cleanMillis(q, now))
    /** What not doing it has saved: whole clean days × the daily cost. */
    fun saved(q: Quit, now: Long) = cleanDays(q, now) * q.costPerDayMinor

    /** A slip: the run so far may become the best, and the count starts again now. */
    fun relapse(q: Quit, now: Long) = q.copy(startMillis = now, bestMillis = best(q, now), relapses = q.relapses + 1, movedMinor = 0)

    /** Saved in this run and not yet moved into a savings wallet. */
    fun unmoved(q: Quit, now: Long) = (saved(q, now) - q.movedMinor).coerceAtLeast(0)

    /** Days celebrated with a notification. */
    val MILESTONES = listOf(1, 3, 7, 14, 30, 60, 90, 180, 365)

    /** How far the run is from the last milestone passed to the next one, and that next one in days; null past the last. */
    fun milestoneProgress(q: Quit, now: Long): Pair<Float, Int>? {
        val days = cleanMillis(q, now).toDouble() / DAY_MS
        val next = MILESTONES.firstOrNull { it > days } ?: return null
        val prev = MILESTONES.lastOrNull { it <= days } ?: 0
        return ((days - prev) / (next - prev)).toFloat() to next
    }

    fun nextMilestoneAt(q: Quit, now: Long): Long? = MILESTONES.map { q.startMillis + it * DAY_MS }.firstOrNull { it > now }

    /** The milestone (in days) reached within the last day, if any; older ones are stale (the alarm came late or the run reset). */
    fun reachedMilestone(q: Quit, now: Long): Int? =
        MILESTONES.lastOrNull { q.startMillis + it * DAY_MS <= now }?.takeIf { now - (q.startMillis + it * DAY_MS) < DAY_MS }

    fun milestoneLabel(days: Int) = when {
        days == 1 -> "1 day"
        days == 365 -> "1 year"
        days % 7 == 0 && days < 30 -> "${days / 7} week${if (days == 7) "" else "s"}"
        else -> "$days days"
    }

    /**
     * Clean days this calendar year: days since tracking began (or Jan 1) with no slip on them, so one slip costs
     * a day, not the whole count. [slips] are this tracker's slip events.
     */
    fun cleanDaysThisYear(q: Quit, slips: List<QuitEvent>, now: Long): Long {
        val today = Dates.dayOf(now)
        val yearStart = java.time.LocalDate.ofEpochDay(today).withDayOfYear(1).toEpochDay()
        val began = Dates.dayOf(minOf(q.startMillis, slips.minOfOrNull { it.prevStartMillis } ?: q.startMillis))
        val slipDays = slips.map { Dates.dayOf(it.atMillis) }.toSet()
        return (maxOf(began, yearStart) until today).count { it !in slipDays }.toLong()
    }

    /** "Your urges happen most around 11 PM, when bored, at home." after two weeks and five urges; null before that. */
    fun urgeSummary(urges: List<QuitEvent>, now: Long): String? {
        if (urges.size < 5 || now - urges.minOf { it.atMillis } < 14 * DAY_MS) return null
        fun <T> mode(xs: List<T>) = xs.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
        val hour = mode(urges.map { Dates.minuteOfDay(it.atMillis) / 60 })!!
        val feeling = mode(urges.map { it.feeling.trim().lowercase() }.filter { it.isNotEmpty() })
        val place = mode(urges.map { it.place.trim().lowercase() }.filter { it.isNotEmpty() })
        return "Your urges happen most around ${Dates.time(hour * 60)}" + (feeling?.let { ", when $it" } ?: "") + (place?.let { ", at $it" } ?: "") + "."
    }

    /** "12 days 4 h", "3 h 20 min", "5 min". */
    fun duration(ms: Long): String {
        val min = ms / 60_000
        val h = min / 60
        val d = h / 24
        return when {
            d > 0 -> "$d day${if (d == 1L) "" else "s"}" + if (h % 24 > 0) " ${h % 24} h" else ""
            h > 0 -> "$h h" + if (min % 60 > 0) " ${min % 60} min" else ""
            else -> "$min min"
        }
    }
}

data class ChallengeProgress(val done: Double, val target: Double, val daysLeft: Long, val finished: Boolean, val ended: Boolean) {
    val fraction: Float get() = if (target <= 0) 0f else (done / target).toFloat().coerceIn(0f, 1f)
}

object ChallengeMath {
    /**
     * Progress so far. Days: days the habit counted as completed in the window. Total: sum of the habit's numbers there.
     * [completedAt] (from [HabitStats]) and [entries] cover the habit's history.
     */
    fun progress(c: Challenge, today: Long, completedAt: (Long) -> Boolean, entries: List<HabitEntry>): ChallengeProgress {
        val last = minOf(c.endDay, today)
        val done = if (c.kind == ChallengeKind.DAYS) (c.startDay..last).count(completedAt).toDouble()
        else entries.filter { it.epochDay in c.startDay..last && it.value > 0 }.sumOf { it.value / 1000.0 }
        return ChallengeProgress(done, c.target, (c.endDay - today + 1).coerceAtLeast(0), done >= c.target, today > c.endDay)
    }
}

/** When a habit tends to happen: completion rate per weekday and the usual time of day. */
data class HabitPattern(val weekdayRates: List<Double?>, val usualMinute: Int?) {
    /** Index 0 = Monday; null where there weren't enough days. */
    val best: Int? get() = weekdayRates.withIndex().filter { it.value != null }.maxByOrNull { it.value!! }?.index
    val worst: Int? get() = weekdayRates.withIndex().filter { it.value != null }.minByOrNull { it.value!! }?.index
}

object HabitInsights {
    /**
     * Over the last [weeks] weeks before today: share of each weekday the habit was completed (null if fewer than 3 such days
     * since it started), and the median time of the check-ins that recorded one.
     */
    fun pattern(completedAt: (Long) -> Boolean, firstDay: Long, today: Long, entries: List<HabitEntry>, weeks: Int = 12): HabitPattern {
        val from = maxOf(firstDay, today - weeks * 7L)
        val days = (from until today).groupBy { java.time.LocalDate.ofEpochDay(it).dayOfWeek.value - 1 }
        val rates = (0..6).map { wd -> days[wd]?.takeIf { it.size >= 3 }?.let { ds -> ds.count(completedAt).toDouble() / ds.size } }
        val times = entries.filter { it.epochDay >= today - 60 && it.at != null && it.value != com.hos.app.core.database.EntryValue.SKIP && it.value != com.hos.app.core.database.EntryValue.NO }
            .map { com.hos.app.core.time.Dates.minuteOfDay(it.at!!) }.sorted()
        return HabitPattern(rates, if (times.size >= 3) times[times.size / 2] else null)
    }
}

/** How long tasks really take compared with their estimates. */
object EstimateMath {
    /** Median of spent ÷ estimate over [samples] (pairs of estimate, spent minutes); null with fewer than 3. */
    fun ratio(samples: List<Pair<Int, Int>>): Double? {
        val r = samples.filter { it.first > 0 && it.second > 0 }.map { it.second.toDouble() / it.first }.sorted()
        if (r.size < 3) return null
        return if (r.size % 2 == 1) r[r.size / 2] else (r[r.size / 2 - 1] + r[r.size / 2]) / 2
    }

    /** "You take about 40% longer than you estimate", or null when estimates are within 10%. */
    fun describe(ratio: Double): String? {
        val pct = Math.round((ratio - 1) * 100).toInt()
        return when {
            pct >= 10 -> "You usually take about $pct% longer than you estimate"
            pct <= -10 -> "You usually finish about ${-pct}% faster than you estimate"
            else -> null
        }
    }
}

/** Eisenhower quadrant for an open task: important = priority 1–2; urgent = overdue or due within a day. */
enum class Quadrant(val title: String, val hint: String) {
    DO("Do now", "Important and urgent"), SCHEDULE("Schedule", "Important, not urgent"),
    DELEGATE("Delegate or batch", "Urgent, less important"), DROP("Drop or later", "Neither");

    companion object {
        fun of(priority: Int, due: Long?, today: Long): Quadrant {
            val important = priority <= 2
            val urgent = due != null && due <= today + 1
            return when {
                important && urgent -> DO
                important -> SCHEDULE
                urgent -> DELEGATE
                else -> DROP
            }
        }
    }
}
