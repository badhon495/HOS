package com.hos.app.core.habits

import com.hos.app.core.database.Challenge
import com.hos.app.core.database.ChallengeKind
import com.hos.app.core.database.HabitEntry
import com.hos.app.core.database.Quit
import kotlin.math.max

object QuitMath {
    private const val DAY_MS = 86_400_000L

    fun cleanMillis(q: Quit, now: Long) = (now - q.startMillis).coerceAtLeast(0)
    fun cleanDays(q: Quit, now: Long) = cleanMillis(q, now) / DAY_MS
    fun best(q: Quit, now: Long) = max(q.bestMillis, cleanMillis(q, now))
    /** What not doing it has saved: whole clean days × the daily cost. */
    fun saved(q: Quit, now: Long) = cleanDays(q, now) * q.costPerDayMinor

    /** A slip: the run so far may become the best, and the count starts again now. */
    fun relapse(q: Quit, now: Long) = q.copy(startMillis = now, bestMillis = best(q, now), relapses = q.relapses + 1)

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
