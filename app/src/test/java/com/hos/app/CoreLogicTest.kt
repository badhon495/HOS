package com.hos.app

import com.hos.app.core.database.Budget
import com.hos.app.core.database.BudgetType
import com.hos.app.core.database.EntryValue
import com.hos.app.core.database.Habit
import com.hos.app.core.database.HabitEntry
import com.hos.app.core.database.HabitKind
import com.hos.app.core.database.PeriodUnit
import com.hos.app.core.database.Task
import com.hos.app.core.database.TaskRepository
import com.hos.app.core.database.Txn
import com.hos.app.core.database.TxnRow
import com.hos.app.core.database.TxnType
import com.hos.app.core.habits.HabitMath
import com.hos.app.core.money.BudgetMath
import com.hos.app.core.money.Expression
import com.hos.app.core.money.Money
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreLogicTest {

    // ---- Money / keypad ----
    @Test fun expressionPrecedence() {
        assertEquals(17.0, Expression.evaluate("2+3×5")!!, 1e-9)
        assertEquals(12.5, Expression.evaluate("10+2.5")!!, 1e-9)
        assertEquals(4.0, Expression.evaluate("10−12÷2")!!, 1e-9)
        assertNull(Expression.evaluate("5+"))
        assertNull(Expression.evaluate("5÷0"))
        assertNull(Expression.evaluate(""))
    }

    @Test fun moneyFormat() {
        assertEquals("৳1,250", Money.format(125_000))
        assertEquals("৳12.50", Money.format(1250))
        assertEquals("−৳3", Money.format(-300))
        assertEquals("+৳3", Money.format(300, signed = true))
        assertEquals("1,000 ৳", Money.format(100_000, symbolAfter = true))
        assertEquals(1999L, Money.toMinor(19.99))
        assertEquals("12.5", Money.toInput(1250))
    }

    // ---- Budget cycles ----
    @Test fun monthlyCycleClampsMonthEndWithoutDrift() {
        val jan31 = LocalDate.of(2026, 1, 31).toEpochDay()
        val b = Budget(name = "b", targetMinor = 100, startEpochDay = jan31, unit = PeriodUnit.MONTH)
        val feb = BudgetMath.cycle(b, LocalDate.of(2026, 2, 15).toEpochDay())!!
        assertEquals(LocalDate.of(2026, 1, 31).toEpochDay(), feb.startDay)
        assertEquals(LocalDate.of(2026, 2, 28).toEpochDay(), feb.endDayExclusive)
        val mar = BudgetMath.cycle(b, LocalDate.of(2026, 3, 30).toEpochDay())!!
        assertEquals(LocalDate.of(2026, 2, 28).toEpochDay(), mar.startDay)
        assertEquals(LocalDate.of(2026, 3, 31).toEpochDay(), mar.endDayExclusive) // back to 31, no drift
        assertNull(BudgetMath.cycle(b, jan31 - 1))
        val prev = BudgetMath.cycle(b, LocalDate.of(2026, 3, 30).toEpochDay(), -1)!!
        assertEquals(jan31, prev.startDay)
    }

    private fun row(type: Int, amount: Long, wallet: Long = 1, to: Long? = null, cat: Long? = null, tags: String = "") =
        TxnRow(Txn(type = type, amountMinor = amount, walletId = wallet, toWalletId = to, categoryId = cat, tags = tags, epochMillis = 0), null, null, null, "w", 1.0, null)

    @Test fun budgetMatching() {
        val food = Budget(name = "food", targetMinor = 1000, startEpochDay = 0, categoryIds = "5")
        assertEquals(300, BudgetMath.total(food, listOf(row(TxnType.EXPENSE, 300, cat = 5), row(TxnType.EXPENSE, 200, cat = 6), row(TxnType.INCOME, 999, cat = 5))))
        val tagged = Budget(name = "t", targetMinor = 1, startEpochDay = 0, tags = "trip")
        assertEquals(50, BudgetMath.total(tagged, listOf(row(TxnType.EXPENSE, 50, tags = "food,trip"), row(TxnType.EXPENSE, 70, tags = "food"))))
        val saving = Budget(name = "s", type = BudgetType.SAVING, targetMinor = 1, startEpochDay = 0, walletIds = "2")
        // income into wallet 2 adds, transfer 1->2 adds, transfer 2->1 subtracts, expense from 2 subtracts, wallet 1 ignored
        val rows = listOf(
            row(TxnType.INCOME, 100, wallet = 2), row(TxnType.TRANSFER, 40, wallet = 1, to = 2),
            row(TxnType.TRANSFER, 10, wallet = 2, to = 1), row(TxnType.EXPENSE, 5, wallet = 2), row(TxnType.INCOME, 1000, wallet = 1),
        )
        assertEquals(125, BudgetMath.total(saving, rows))
    }

    @Test fun safePerDay() {
        val c = com.hos.app.core.money.Cycle(0, 10)
        assertEquals(100, BudgetMath.safePerDay(1000, 500, c, 5)) // 500 left over 5 days
        assertEquals(0, BudgetMath.safePerDay(1000, 1500, c, 5))
    }

    // ---- Habits (Loop port) ----
    private val today = 20_000L
    private fun yes(vararg daysAgo: Int) = daysAgo.map { HabitEntry(1, today - it, EntryValue.YES_MANUAL) }

    @Test fun scoreFormulaMatchesLoop() {
        // Golden values from uhabits-core ScoreTest.
        assertEquals(0.051922, HabitMath.step(1.0, 0.0, 1.0), 1e-6)
        assertEquals(0.525961, HabitMath.step(1.0, 0.5, 1.0), 1e-6)
        assertEquals(0.515157, HabitMath.step(1.0 / 3, 0.5, 1.0), 1e-6)
        assertEquals(0.727263, HabitMath.step(1.0 / 3, 0.75, 0.0), 1e-6)
    }

    @Test fun dailyHabitStreaksAndScore() {
        val h = Habit(id = 1, goalId = 1, name = "x")
        val s = HabitMath.compute(h, yes(0, 1, 2, 4, 5), today)
        assertTrue(s.doneToday)
        assertEquals(3, s.currentStreak)
        assertEquals(3, s.bestStreak)
        assertTrue(s.scoreToday > 0 && s.scoreToday < 1)
        // Today not yet done: streak ending yesterday stays alive.
        val y = HabitMath.compute(h, yes(1, 2), today)
        assertEquals(2, y.currentStreak)
        assertFalse(y.doneToday)
        assertTrue(y.dueToday)
    }

    @Test fun weeklyHabitFillsYesAuto() {
        val h = Habit(id = 1, goalId = 1, name = "gym", freqNum = 3, freqDen = 7)
        val s = HabitMath.compute(h, yes(2, 1, 0), today)
        // 3 of 3 done: window covers the following days as YES_AUTO.
        assertEquals(EntryValue.YES_AUTO, s.computedAt(today + 1))
        assertTrue(s.completedAt(today + 1))
        val partial = HabitMath.compute(h, yes(1), today)
        assertEquals(EntryValue.UNKNOWN, partial.computedAt(today))
        assertTrue(partial.dueToday)
    }

    @Test fun skipDoesNotBreakStreak() {
        val h = Habit(id = 1, goalId = 1, name = "x")
        val entries = yes(0, 2) + HabitEntry(1, today - 1, EntryValue.SKIP)
        assertEquals(3, HabitMath.compute(h, entries, today).currentStreak)
    }

    @Test fun numericalAtLeast() {
        val h = Habit(id = 1, goalId = 1, name = "read", kind = HabitKind.NUMERICAL, targetValue = 10.0)
        val s = HabitMath.compute(h, listOf(HabitEntry(1, today, 12_000), HabitEntry(1, today - 1, 5_000)), today)
        assertTrue(s.completedAt(today))
        assertFalse(s.completedAt(today - 1))
        assertTrue(s.doneToday)
    }

    // ---- Tasks ----
    @Test fun quickAddParsing() {
        val q = TaskRepository.parseQuickAdd("Pay rent tomorrow !1 #home", 100)
        assertEquals("Pay rent", q.title)
        assertEquals(1, q.priority)
        assertEquals(101L, q.dueEpochDay)
        assertEquals("home", q.tags)
        assertEquals(4, TaskRepository.parseQuickAdd("Just text", 100).priority)
    }

    @Test fun recurringTaskNextOccurrence() {
        val t = Task(id = 7, title = "t", dueEpochDay = 100, repeatUnit = PeriodUnit.WEEK, remindAtMillis = 1_000L)
        val n = TaskRepository.nextOccurrence(t, today = 103)!!
        assertEquals(0L, n.id)
        assertEquals(107L, n.dueEpochDay)
        assertEquals(1_000L + 7 * 86_400_000L, n.remindAtMillis)
        val fromDone = TaskRepository.nextOccurrence(t.copy(repeatFromCompletion = true), today = 103)!!
        assertEquals(110L, fromDone.dueEpochDay)
        assertNull(TaskRepository.nextOccurrence(t.copy(repeatUnit = null), 103))
    }
}
