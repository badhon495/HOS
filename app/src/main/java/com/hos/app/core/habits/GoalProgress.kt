package com.hos.app.core.habits

/**
 * One life-goal score from its parts, each 0..1, skipping parts the goal doesn't use:
 * habit strength, share of linked tasks done, savings toward wallet goals.
 */
data class GoalProgress(val habits: Double?, val tasks: Double?, val savings: Double?) {
    val overall: Double get() = listOfNotNull(habits, tasks, savings).let { if (it.isEmpty()) 0.0 else it.average() }

    companion object {
        fun of(habitScores: List<Double>, tasksDone: Int, tasksTotal: Int, saved: Long, savingGoal: Long) = GoalProgress(
            habits = habitScores.takeIf { it.isNotEmpty() }?.average(),
            tasks = if (tasksTotal > 0) tasksDone.toDouble() / tasksTotal else null,
            savings = if (savingGoal > 0) (saved.toDouble() / savingGoal).coerceIn(0.0, 1.0) else null,
        )
    }
}
