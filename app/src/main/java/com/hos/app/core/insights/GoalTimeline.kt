package com.hos.app.core.insights

/** One day on a life goal's timeline. */
data class TimelineDay(
    val day: Long,
    val habits: List<String>,
    val tasks: List<String>,
    /** Signed amounts: expenses negative. */
    val money: List<Pair<String, Long>>,
    val note: String?,
)

object GoalTimeline {
    /**
     * Days in [days] (newest first) where something happened for the goal. A check-in note is shown
     * only on days with other goal activity, so the feed stays about the goal.
     */
    fun build(
        days: LongRange,
        habits: List<Pair<String, (Long) -> Boolean>>,
        tasksDone: List<Pair<String, Long>>,
        money: List<Triple<String, Long, Long>>, // title, signed amount, day
        notes: Map<Long, String>,
    ): List<TimelineDay> {
        val tasksByDay = tasksDone.groupBy({ it.second }, { it.first })
        val moneyByDay = money.groupBy({ it.third }, { it.first to it.second })
        return days.reversed().mapNotNull { d ->
            val h = habits.filter { (_, done) -> done(d) }.map { it.first }
            val t = tasksByDay[d].orEmpty()
            val m = moneyByDay[d].orEmpty()
            if (h.isEmpty() && t.isEmpty() && m.isEmpty()) null
            else TimelineDay(d, h, t, m, notes[d]?.takeIf { it.isNotBlank() })
        }
    }
}
