package com.hos.app.core.notifications

import com.hos.app.HosApplication
import com.hos.app.core.database.TxnType
import com.hos.app.core.habits.observeStats
import com.hos.app.core.money.BudgetMath
import com.hos.app.core.money.Money
import com.hos.app.core.time.Dates
import kotlinx.coroutines.flow.first

/** Morning summary: what today holds. Null when there is nothing to say. */
object DailySummary {
    suspend fun text(app: HosApplication): Pair<String, String>? {
        val s = app.prefs.current()
        val today = Dates.today()
        val tasksLeft = app.database.taskDao().observeLeftToday(today).first()
        val planned = if (s.planDay == today) BudgetMath.ids(s.planTasks).size + BudgetMath.ids(s.planHabits).size else 0
        val habits = app.database.habitDao().observeStats(today).first().count { it.dueToday && !it.doneToday }
        val bills = app.database.moneyDao().allRecurring()
            .filter { it.type == TxnType.EXPENSE && Dates.dayOf(it.nextMillis) == today }
            .sumOf { it.amountMinor }
        val debts = app.database.moneyDao().openDebtsWithDue().filter { it.dueEpochDay == today }
        val overdue = app.database.taskDao().overdue(today).size
        // First of the month: a gentle look at parked ideas.
        val someday = if (java.time.LocalDate.ofEpochDay(today).dayOfMonth == 1) app.database.taskDao().somedayCount() else 0
        val parts = listOfNotNull(
            if (planned > 0) "$planned planned" else null,
            if (tasksLeft > 0) "$tasksLeft task${if (tasksLeft == 1) "" else "s"} due" else null,
            if (habits > 0) "$habits habit${if (habits == 1) "" else "s"}" else null,
            if (bills > 0) "${Money.format(bills, s.currencySymbol, s.symbolAfter, s.privacyMode)} in bills" else null,
            if (debts.isNotEmpty()) "${debts.size} debt${if (debts.size == 1) "" else "s"} due" else null,
            if (overdue > 0) "$overdue overdue to sort" else null,
            if (someday > 0) "$someday someday idea${if (someday == 1) "" else "s"} — anything to bring in?" else null,
        )
        if (parts.isEmpty()) return null
        return "Good morning — today" to parts.joinToString(" · ")
    }
}
