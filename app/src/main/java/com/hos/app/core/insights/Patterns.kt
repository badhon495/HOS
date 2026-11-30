package com.hos.app.core.insights

import kotlin.math.abs

/** A link found between two parts of someone's own data over recent days. */
sealed interface Pattern {
    val strength: Double
    /** Average daily spending on days [habit] was done vs missed. */
    data class HabitSpend(val habit: String, val done: Long, val missed: Long) : Pattern {
        override val strength get() = abs(done - missed).toDouble() / maxOf(done, missed).coerceAtLeast(1)
    }
    /** Average mood (1..5) on days [habit] was done vs missed. */
    data class HabitMood(val habit: String, val done: Double, val missed: Double) : Pattern {
        override val strength get() = abs(done - missed) / 4
    }
    /** Average mood on days at least one task was finished vs days with none. */
    data class TasksMood(val withTasks: Double, val without: Double) : Pattern {
        override val strength get() = abs(withTasks - without) / 4
    }
    /** Average spending on good-mood (4–5) vs bad-mood (1–2) days. */
    data class MoodSpend(val good: Long, val bad: Long) : Pattern {
        override val strength get() = abs(good - bad).toDouble() / maxOf(good, bad).coerceAtLeast(1)
    }
}

object Patterns {
    private const val MIN_DAYS = 5
    private const val MIN_SPEND_GAP = 0.2
    private const val MIN_MOOD_GAP = 0.5

    /**
     * [days]: finished days to look at. [spend]: spending per day (missing = 0).
     * [habits]: name to "was it done that day". [moods]: mood per day where checked in.
     * Needs [MIN_DAYS] days on each side before claiming anything; strongest first, at most [limit].
     */
    fun find(
        days: List<Long>, spend: Map<Long, Long>, habits: List<Pair<String, (Long) -> Boolean>>, moods: Map<Long, Int>, limit: Int = 4,
        tasksDone: Map<Long, Int> = emptyMap(),
    ): List<Pattern> {
        val out = ArrayList<Pattern>()
        fun avg(ds: List<Long>) = ds.sumOf { spend[it] ?: 0L } / ds.size
        for ((name, done) in habits) {
            val (on, off) = days.partition(done)
            if (on.size >= MIN_DAYS && off.size >= MIN_DAYS) {
                val p = Pattern.HabitSpend(name, avg(on), avg(off))
                if (p.strength >= MIN_SPEND_GAP) out += p
            }
            val mOn = on.mapNotNull { moods[it] }
            val mOff = off.mapNotNull { moods[it] }
            if (mOn.size >= MIN_DAYS && mOff.size >= MIN_DAYS) {
                val p = Pattern.HabitMood(name, mOn.average(), mOff.average())
                if (abs(p.done - p.missed) >= MIN_MOOD_GAP) out += p
            }
        }
        if (tasksDone.isNotEmpty()) {
            val (busy, idle) = days.filter { it in moods }.partition { (tasksDone[it] ?: 0) > 0 }
            if (busy.size >= MIN_DAYS && idle.size >= MIN_DAYS) {
                val p = Pattern.TasksMood(busy.map { moods[it]!! }.average(), idle.map { moods[it]!! }.average())
                if (abs(p.withTasks - p.without) >= MIN_MOOD_GAP) out += p
            }
        }
        val good = days.filter { (moods[it] ?: 0) >= 4 }
        val bad = days.filter { moods[it] in 1..2 }
        if (good.size >= 3 && bad.size >= 3) {
            val p = Pattern.MoodSpend(avg(good), avg(bad))
            if (p.strength >= MIN_SPEND_GAP) out += p
        }
        return out.sortedByDescending { it.strength }.take(limit)
    }
}
