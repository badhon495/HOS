package com.hos.app.core.habits

import androidx.compose.runtime.Immutable
import com.hos.app.core.database.EntryValue
import com.hos.app.core.database.Habit
import com.hos.app.core.database.HabitEntry
import com.hos.app.core.database.HabitKind
import com.hos.app.core.database.TargetType
import com.hos.app.core.database.HabitDao
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** Day range [from, to] (inclusive) with one computed value and score per day. Index 0 = [from]. */
@Immutable
class HabitStats(
    val habit: Habit,
    val from: Long,
    val to: Long,
    /** Computed entry per day: yes/no uses [EntryValue] (incl. YES_AUTO); numerical = amount × 1000 or UNKNOWN. */
    val computed: IntArray,
    val completed: BooleanArray,
    val scores: DoubleArray,
    val today: Long,
    /** Raw user entry today (no YES_AUTO). */
    val todayRaw: HabitEntry?,
    val streaks: List<LongRange>,
) {
    fun index(day: Long): Int = (day - from).toInt()
    fun computedAt(day: Long): Int = if (day in from..to) computed[index(day)] else EntryValue.UNKNOWN
    fun completedAt(day: Long): Boolean = day in from..to && completed[index(day)]
    fun scoreAt(day: Long): Double = if (day in from..to) scores[index(day)] else 0.0
    val scoreToday: Double get() = scoreAt(today)

    val doneToday: Boolean
        get() = if (habit.kind == HabitKind.YES_NO) todayRaw?.value == EntryValue.YES_MANUAL else completedAt(today)

    /** Needs action today: not auto-satisfied by the frequency window and not skipped. */
    val dueToday: Boolean
        get() = when (todayRaw?.value) {
            EntryValue.SKIP -> false
            else -> HabitMath.isScheduled(habit, today) && (doneToday || habit.kind == HabitKind.NUMERICAL || computedAt(today) != EntryValue.YES_AUTO)
        }

    /** Streak still alive: ends today, or yesterday when today isn't done yet. */
    val currentStreak: Int
        get() {
            val s = streaks.firstOrNull() ?: return 0
            return if (s.last >= today - 1) (s.last - s.first + 1).toInt() else 0
        }
    val bestStreak: Int get() = streaks.maxOfOrNull { (it.last - it.first + 1).toInt() } ?: 0
}

/**
 * Port of Loop Habit Tracker's model (uhabits-core EntryList / ScoreList /
 * StreakList): YES_AUTO intervals for non-daily habits, exponential-decay
 * score, streaks over completed days.
 */
object HabitMath {

    private data class Interval(val begin: Long, val center: Long, val end: Long)

    /** Whether a single day's own entry counts as done (used for per-day savings rewards). */
    fun isDoneValue(habit: Habit, value: Int?): Boolean = when {
        value == null || value == EntryValue.UNKNOWN -> false
        habit.kind != HabitKind.NUMERICAL -> value == EntryValue.YES_MANUAL
        value < 0 -> false
        habit.targetType == TargetType.AT_LEAST -> value / 1000.0 >= habit.targetValue
        else -> value / 1000.0 <= habit.targetValue
    }

    /** Whether [day] is one of the habit's scheduled weekdays (epoch day 0 was a Thursday). */
    fun isScheduled(habit: Habit, day: Long): Boolean = habit.scheduleDays and (1 shl Math.floorMod(day + 3, 7).toInt()) != 0

    /** "Times per day" habits: measurable, at least N, counted in "times"; a tap adds one. */
    fun isCounter(habit: Habit): Boolean =
        habit.kind == HabitKind.NUMERICAL && habit.targetType == TargetType.AT_LEAST && habit.unit == COUNTER_UNIT
    const val COUNTER_UNIT = "times"

    /**
     * "Graduate" (fade the app out, not the habit): a plain daily yes/no habit tracked 60+ days and
     * done on 85%+ of the last 60 can move to a once-a-week check.
     */
    fun canGraduate(s: HabitStats): Boolean {
        val h = s.habit
        if (h.isArchived || h.kind != HabitKind.YES_NO || h.freqNum != 1 || h.freqDen != 1 || h.scheduleDays and 127 != 127) return false
        if (s.from > s.today - GRADUATE_DAYS) return false
        val done = (s.today - GRADUATE_DAYS until s.today).count { s.computedAt(it) == EntryValue.YES_MANUAL }
        return done >= GRADUATE_DAYS * 0.85
    }

    /** Once a week from now on; a reminder, if set, fires only on today's weekday. */
    fun graduated(h: Habit, today: Long): Habit =
        h.copy(freqNum = 1, freqDen = 7, reminderDays = 1 shl Math.floorMod(today + 3, 7).toInt())

    const val GRADUATE_DAYS = 60

    fun compute(habit: Habit, entries: List<HabitEntry>, today: Long): HabitStats {
        val known = entries.filter { it.value != EntryValue.UNKNOWN }.sortedByDescending { it.epochDay }
        val numerical = habit.kind == HabitKind.NUMERICAL
        val num = habit.freqNum.coerceAtLeast(1)
        val den = habit.freqDen.coerceAtLeast(num)

        val intervals = if (numerical) emptyList() else snap(buildIntervals(num, den, known))
        var from = known.lastOrNull()?.epochDay ?: today
        var to = max(today, known.firstOrNull()?.epochDay ?: today)
        intervals.forEach { from = min(from, it.begin); to = max(to, it.end) }

        val size = (to - from + 1).toInt()
        val computed = IntArray(size) { EntryValue.UNKNOWN }
        if (!numerical) {
            intervals.forEach { iv -> for (d in iv.begin..iv.end) computed[(d - from).toInt()] = EntryValue.YES_AUTO }
        }
        known.forEach { e ->
            val i = (e.epochDay - from).toInt()
            computed[i] = when {
                numerical -> e.value
                computed[i] == EntryValue.UNKNOWN || e.value == EntryValue.SKIP || e.value == EntryValue.YES_MANUAL -> e.value
                else -> EntryValue.YES_AUTO
            }
        }

        // Unscheduled days with no entry act as skips: they neither break the streak nor drag the score.
        if (habit.scheduleDays and 127 != 127) {
            for (i in 0 until size) if (computed[i] == EntryValue.UNKNOWN && !isScheduled(habit, from + i)) computed[i] = EntryValue.SKIP
        }

        val completed = BooleanArray(size)
        if (numerical) {
            // shortcut: numeric completion uses a rolling den-day window, not Loop's calendar-aligned week/month; fine for daily targets.
            var sum = 0L
            for (i in 0 until size) {
                sum += max(0, computed[i])
                if (i - den >= 0) sum -= max(0, computed[i - den])
                val total = sum / 1000.0
                completed[i] = if (computed[i] == EntryValue.SKIP) !isScheduled(habit, from + i)
                else if (habit.targetType == TargetType.AT_LEAST) total >= habit.targetValue
                else computed[i] >= 0 && total <= habit.targetValue
            }
        } else {
            for (i in 0 until size) completed[i] = computed[i] != EntryValue.NO && computed[i] != EntryValue.UNKNOWN
        }

        val scores = scores(habit, computed, num, den)
        val streaks = streaks(completed, from, today)
        val todayRaw = entries.firstOrNull { it.epochDay == today }
        return HabitStats(habit, from, to, computed, completed, scores, today, todayRaw, streaks)
    }

    /** Loop: Score.compute — exponential moving average, half-life 13 days for daily habits. */
    fun step(frequency: Double, previous: Double, checkmark: Double): Double {
        val multiplier = 0.5.pow(sqrt(frequency) / 13.0)
        return previous * multiplier + checkmark * (1 - multiplier)
    }

    private fun scores(habit: Habit, values: IntArray, num0: Int, den0: Int): DoubleArray {
        val numerical = habit.kind == HabitKind.NUMERICAL
        val atMost = numerical && habit.targetType == TargetType.AT_MOST
        val freq = num0.toDouble() / den0
        var num = num0
        var den = den0
        if (!numerical && freq < 1.0) { num *= 2; den *= 2 }
        val out = DoubleArray(values.size)
        val window = ArrayDeque<Int>()
        var rolling = 0.0
        var prev = if (atMost) 1.0 else 0.0
        val target = habit.targetValue
        for (i in values.indices) {
            val v = values[i]
            if (v != EntryValue.SKIP) {
                window.addLast(v)
                if (window.size > den) {
                    val oldest = window.removeFirst()
                    if (numerical) rolling -= max(0, oldest) else if (oldest == EntryValue.YES_MANUAL) rolling -= 1.0
                }
                val pct = if (numerical) {
                    rolling += max(0, v)
                    val sum = rolling / 1000
                    if (!atMost) { if (target > 0) min(1.0, sum / target) else 1.0 }
                    else { if (target > 0) (1 - (sum - target) / target).coerceIn(0.0, 1.0) else if (sum > 0) 0.0 else 1.0 }
                } else {
                    if (v == EntryValue.YES_MANUAL) rolling += 1.0
                    min(1.0, rolling / num)
                }
                prev = step(freq, prev, pct)
            }
            out[i] = prev
        }
        return out
    }

    /** Entries newest first. Each group of [num] YES_MANUAL days opens a [den]-day window. */
    private fun buildIntervals(num: Int, den: Int, entries: List<HabitEntry>): List<Interval> {
        val yes = entries.filter { it.value == EntryValue.YES_MANUAL }
        val out = ArrayList<Interval>()
        for (i in num - 1 until yes.size) {
            val begin = yes[i].epochDay
            val center = yes[i - num + 1].epochDay
            if (center - begin < den) out += Interval(begin, center, begin + den - 1)
        }
        return out
    }

    /** Loop's snapIntervalsTogether: slide older windows back so they don't overlap newer ones. */
    private fun snap(intervals: List<Interval>): List<Interval> {
        val list = intervals.toMutableList()
        for (i in 1 until list.size) {
            val curr = list[i]
            val next = list[i - 1]
            val gapNextToCurrent = curr.end - next.begin
            val gapCenterToEnd = curr.end - curr.center
            if (gapNextToCurrent >= 0) {
                val shift = min(gapCenterToEnd, gapNextToCurrent + 1)
                list[i] = Interval(curr.begin - shift, curr.center, curr.end - shift)
            }
        }
        return list
    }

    /** Runs of completed days up to [today], newest first. */
    private fun streaks(completed: BooleanArray, from: Long, today: Long): List<LongRange> {
        val out = ArrayList<LongRange>()
        var runEnd = -1L
        val last = min(completed.size - 1, (today - from).toInt())
        for (i in last downTo 0) {
            val day = from + i
            if (completed[i]) {
                if (runEnd < 0) runEnd = day
            } else if (runEnd >= 0) {
                out += (day + 1)..runEnd
                runEnd = -1
            }
        }
        if (runEnd >= 0) out += from..runEnd
        return out
    }

    fun frequencyLabel(h: Habit): String {
        val base = if (isCounter(h)) "${h.targetValue.toInt()} times a day" else frequencyLabel(h.freqNum, h.freqDen)
        if (h.scheduleDays and 127 == 127) return base
        val days = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").filterIndexed { i, _ -> h.scheduleDays and (1 shl i) != 0 }
        return (if (base == "Every day") "" else "$base · ") + days.joinToString(", ")
    }

    fun frequencyLabel(num: Int, den: Int): String = when {
        num == 1 && den == 1 -> "Every day"
        num == 1 && den == 7 -> "Once a week"
        num == 1 -> "Every $den days"
        den == 7 -> "$num times a week"
        den == 30 -> "$num times a month"
        else -> "$num times in $den days"
    }
}

/** All non-archived habits with computed stats, recomputed off the main thread on any habit/entry change. */
fun HabitDao.observeStats(today: Long, includeArchived: Boolean = false): Flow<List<HabitStats>> =
    // Watches the habits and their change counters (a few small rows), not every entry: a tick re-reads one habit.
    combine(observeHabits(), observeRevs()) { habits, revs ->
        val rev = revs.associate { it.habitId to it.rev }
        habits.filter { includeArchived || !it.isArchived }.map { h -> cachedCompute(this, h, rev[h.id] ?: 0L, today) }
    }.flowOn(Dispatchers.Default)

/** Last result per habit, valid while the habit row, its entry counter and the day are unchanged. */
private class CachedStats(val rev: Long, val stats: HabitStats)
// Keyed by DAO too: counters are per database (tests open several).
private val statsCache = ConcurrentHashMap<Pair<HabitDao, Long>, CachedStats>()

private suspend fun cachedCompute(dao: HabitDao, habit: Habit, rev: Long, today: Long): HabitStats {
    val key = dao to habit.id
    statsCache[key]?.let { c -> if (c.rev == rev && c.stats.today == today && c.stats.habit == habit) return c.stats }
    // [rev] was read before these entries, so a write in between only makes the next emission recompute again.
    return HabitMath.compute(habit, dao.entries(habit.id), today).also { statsCache[key] = CachedStats(rev, it) }
}

private val sharedScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
private val shared = ConcurrentHashMap<Pair<HabitDao, Long>, SharedFlow<List<HabitStats>>>()

/**
 * [observeStats] for screens: every screen open on the same day shares one live query and computation
 * instead of each reading the whole entry table. One-shot reads (`first()` after a write) use [observeStats],
 * which always queries fresh.
 */
fun HabitDao.sharedStats(today: Long, includeArchived: Boolean = false): Flow<List<HabitStats>> {
    if (shared.size > 8) shared.clear() // old days; flows already collected keep working
    val all = shared.getOrPut(this to today) {
        // replayExpiration 0: once nobody watches, drop the cached list so a later subscriber never sees stale data.
        observeStats(today, includeArchived = true).shareIn(sharedScope, SharingStarted.WhileSubscribed(5_000, 0), replay = 1)
    }
    return if (includeArchived) all else all.map { list -> list.filter { !it.habit.isArchived } }
}
